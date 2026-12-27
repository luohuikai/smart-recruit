package com.recruit.biz.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.recruit.biz.dto.TalentAddRequest;
import com.recruit.biz.dto.TalentUpdateRequest;
import com.recruit.biz.entity.TalentPool;
import com.recruit.biz.service.TalentPoolService;
import com.recruit.common.auth.RequireRole;
import com.recruit.common.result.Result;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 人才库接口（HR）
 */
@RestController
@RequestMapping("/biz/talents")
@RequiredArgsConstructor
@RequireRole("HR")
public class TalentPoolController {

    private final TalentPoolService talentPoolService;

    @PostMapping("/add")
    public Result<TalentPool> add(@Valid @RequestBody TalentAddRequest req) {
        return Result.ok(talentPoolService.add(req));
    }

    @GetMapping("/list")
    public Result<IPage<Map<String, Object>>> list(@RequestParam(required = false) String keyword,
                                                   @RequestParam(defaultValue = "1") int page,
                                                   @RequestParam(defaultValue = "10") int size) {
        return Result.ok(talentPoolService.page(keyword, page, size));
    }

    @PutMapping("/{id}")
    public Result<Void> update(@PathVariable Long id, @RequestBody TalentUpdateRequest req) {
        talentPoolService.update(id, req);
        return Result.ok();
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        talentPoolService.delete(id);
        return Result.ok();
    }
}
