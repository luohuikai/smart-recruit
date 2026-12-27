package com.recruit.biz.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.recruit.biz.cache.ResultCache;
import com.recruit.biz.entity.Application;
import com.recruit.biz.entity.Resume;
import com.recruit.biz.feign.AgentFeignClient;
import com.recruit.biz.mapper.ApplicationMapper;
import com.recruit.biz.mapper.ResumeMapper;
import com.recruit.biz.util.AiResults;
import com.recruit.common.auth.UserContext;
import com.recruit.common.cache.CacheKeys;
import com.recruit.common.exception.BusinessException;
import com.recruit.common.result.Result;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 简历上传与解析服务
 * 流程: 上传文件(pdf/docx/txt) -> 本地提取文本 -> Feign 调用 agent-service AI解析 -> 保存结构化结果
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ResumeService {

    private static final List<String> ALLOWED_TYPES = List.of("pdf", "docx", "txt");

    private final ResumeMapper resumeMapper;
    private final ApplicationMapper applicationMapper;
    private final AgentFeignClient agentFeignClient;
    private final ObjectMapper objectMapper;
    private final ResultCache cache;

    @Value("${app.upload-dir:./uploads}")
    private String uploadDir;

    public Resume upload(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(400, "请选择要上传的简历文件");
        }
        String originalName = StringUtils.hasText(file.getOriginalFilename()) ? file.getOriginalFilename() : "resume.txt";
        String ext = "";
        int dotIndex = originalName.lastIndexOf('.');
        if (dotIndex >= 0) {
            ext = originalName.substring(dotIndex + 1).toLowerCase();
        }
        if (!ALLOWED_TYPES.contains(ext)) {
            throw new BusinessException(400, "仅支持 pdf / docx / txt 格式的简历文件");
        }
        String text;
        try {
            text = extractText(file.getBytes(), ext);
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.warn("简历文本抽取失败: {}", e.getMessage());
            throw new BusinessException(400, "简历文件解析失败，请确认文件内容有效");
        }
        if (!StringUtils.hasText(text)) {
            throw new BusinessException(400, "未能从文件中提取到文本内容，请检查文件是否为扫描件或空文件");
        }
        text = text.replace("\uFEFF", "").trim();
        if (text.length() > 20000) {
            text = text.substring(0, 20000);
        }

        Long seekerId = UserContext.userId();
        String storedName = seekerId + "_" + System.currentTimeMillis() + "_"
                + UUID.randomUUID().toString().substring(0, 8) + "." + ext;
        Path dir = Paths.get(uploadDir, "resume");
        try {
            Files.createDirectories(dir);
            Files.write(dir.resolve(storedName), file.getBytes());
        } catch (IOException e) {
            log.error("简历文件保存失败", e);
            throw new BusinessException(500, "简历文件保存失败");
        }

        Resume resume = new Resume();
        resume.setSeekerId(seekerId);
        resume.setFileName(originalName);
        resume.setFilePath("resume/" + storedName);
        resume.setFileType(ext);
        resume.setRawText(text);
        resume.setStatus("UPLOADED");
        Long count = resumeMapper.selectCount(new LambdaQueryWrapper<Resume>().eq(Resume::getSeekerId, seekerId));
        resume.setIsDefault(count == 0 ? 1 : 0);
        try {
            resumeMapper.insert(resume);
        } catch (RuntimeException e) {
            // 记录没写进去就把刚落盘的文件删掉，避免留下孤儿文件
            deleteFileQuietly(resume.getFilePath());
            throw e;
        }
        return parseWithAgent(resume);
    }

    private void deleteFileQuietly(String filePath) {
        try {
            Files.deleteIfExists(Paths.get(uploadDir).resolve(filePath));
        } catch (IOException e) {
            log.warn("删除简历文件失败: {}", e.getMessage());
        }
    }

    public List<Resume> myList() {
        return resumeMapper.selectList(new LambdaQueryWrapper<Resume>()
                .eq(Resume::getSeekerId, UserContext.userId())
                .orderByDesc(Resume::getIsDefault)
                .orderByDesc(Resume::getId));
    }

    /**
     * 简历详情。简历包含手机号等个人信息，只有本人、以及收到过这份简历的 HR 可以查看；
     * HR 必须是经手过这份简历的（该简历随投递发到了自己发布的岗位），不能按 ID 读取任意简历。
     */
    public Resume detail(Long id) {
        Resume resume = resumeMapper.selectById(id);
        if (resume == null) {
            throw new BusinessException(404, "简历不存在");
        }
        String role = UserContext.role();
        Long userId = UserContext.userId();
        boolean owner = "SEEKER".equals(role) && resume.getSeekerId().equals(userId);
        boolean received = "HR".equals(role) && applicationMapper.selectCount(new LambdaQueryWrapper<Application>()
                .eq(Application::getResumeId, id).eq(Application::getHrUserId, userId)) > 0;
        if (!owner && !received) {
            throw new BusinessException(403, "无权查看该简历");
        }
        return resume;
    }

    public void setDefault(Long id) {
        Resume resume = getOwnResume(id);
        resumeMapper.update(null, new LambdaUpdateWrapper<Resume>()
                .eq(Resume::getSeekerId, UserContext.userId())
                .set(Resume::getIsDefault, 0));
        resumeMapper.update(null, new LambdaUpdateWrapper<Resume>()
                .eq(Resume::getId, resume.getId())
                .set(Resume::getIsDefault, 1));
        // 推荐默认按“默认简历”算：换了默认简历，上一次的推荐结果就不能再用了
        cache.evict(CacheKeys.recommend(resume.getSeekerId()));
    }

    public void delete(Long id) {
        Resume resume = getOwnResume(id);
        try {
            if (StringUtils.hasText(resume.getFilePath())) {
                Files.deleteIfExists(Paths.get(uploadDir).resolve(resume.getFilePath()));
            }
        } catch (IOException e) {
            log.warn("删除简历文件失败: {}", e.getMessage());
        }
        resumeMapper.deleteById(id);
        // 若删除的是默认简历，将最新一份设为默认
        if (resume.getIsDefault() != null && resume.getIsDefault() == 1) {
            Resume latest = resumeMapper.selectOne(new LambdaQueryWrapper<Resume>()
                    .eq(Resume::getSeekerId, UserContext.userId())
                    .orderByDesc(Resume::getId).last("LIMIT 1"));
            if (latest != null) {
                latest.setIsDefault(1);
                resumeMapper.updateById(latest);
            }
        }
        resumeChanged(resume);
    }

    public Resume reparse(Long id) {
        Resume resume = getOwnResume(id);
        if (!StringUtils.hasText(resume.getRawText())) {
            throw new BusinessException(400, "简历文本为空，无法解析");
        }
        return parseWithAgent(resume);
    }

    private Resume getOwnResume(Long id) {
        Resume resume = resumeMapper.selectById(id);
        if (resume == null) {
            throw new BusinessException(404, "简历不存在");
        }
        if (!resume.getSeekerId().equals(UserContext.userId())) {
            throw new BusinessException(403, "无权操作该简历");
        }
        return resume;
    }

    /** 调用 agent-service 解析简历，失败时保留原始文本并标记状态 */
    private Resume parseWithAgent(Resume resume) {
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("text", resume.getRawText());
            body.put("refId", resume.getId());
            Result<Map<String, Object>> result = agentFeignClient.parseResume(body);
            if (result != null && result.getCode() == 200 && result.getData() != null) {
                Map<String, Object> parsed = new LinkedHashMap<>(result.getData());
                resume.setParseSource(AiResults.source(parsed));
                // 来源、耗时、token 用量是这一次调用的属性，不属于候选人档案，不写进 parsed_json
                parsed.remove(AiResults.META_KEY);
                resume.setParsedJson(objectMapper.writeValueAsString(parsed));
                resume.setStatus("PARSED");
            } else {
                resume.setStatus("FAILED");
            }
        } catch (Exception e) {
            log.warn("调用 AI 简历解析失败: {}", e.getMessage());
            resume.setStatus("FAILED");
        }
        resumeMapper.updateById(resume);
        if (!"PARSED".equals(resume.getStatus())) {
            // 解析失败时不保留上一次的来源标记（updateById 不写空值，所以单独清）
            resumeMapper.update(null, new LambdaUpdateWrapper<Resume>()
                    .eq(Resume::getId, resume.getId()).set(Resume::getParseSource, null));
        }
        resumeChanged(resume);
        return resumeMapper.selectById(resume.getId());
    }

    /** 简历变了，按它算过的结果都不再可信：清掉这个人的推荐结果缓存，和这份简历对各岗位的匹配分 */
    private void resumeChanged(Resume resume) {
        cache.evict(CacheKeys.recommend(resume.getSeekerId()));
        cache.evict(CacheKeys.match(resume.getId()));
    }

    /** 从文件字节中提取纯文本 */
    private String extractText(byte[] bytes, String ext) throws Exception {
        switch (ext) {
            case "txt":
                return new String(bytes, StandardCharsets.UTF_8);
            case "docx":
                try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(bytes))) {
                    StringBuilder sb = new StringBuilder();
                    for (XWPFParagraph p : doc.getParagraphs()) {
                        sb.append(p.getText()).append('\n');
                    }
                    for (XWPFTable table : doc.getTables()) {
                        for (XWPFTableRow row : table.getRows()) {
                            for (XWPFTableCell cell : row.getTableCells()) {
                                sb.append(cell.getText()).append(' ');
                            }
                            sb.append('\n');
                        }
                    }
                    return sb.toString();
                }
            case "pdf":
                try (PDDocument doc = Loader.loadPDF(bytes)) {
                    return new PDFTextStripper().getText(doc);
                }
            default:
                throw new BusinessException(400, "不支持的文件类型");
        }
    }
}
