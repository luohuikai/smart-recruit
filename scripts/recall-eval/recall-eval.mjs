// 岗位推荐召回的对照评估：给 5 份不同方向的简历各请求 2 次岗位推荐，把结果、用量和耗时存成 JSON。
// 改造前后各跑一次（baseline.json / after.json 就是当时的两次输出），再用 compare.mjs 比较推荐结果的重合度和成本。
// 结论见 docs/系统设计说明.md 4.9；以后再改推荐召回时，可以照这个办法重新量一次。
// 用法：node scripts/recall-eval/recall-eval.mjs <输出.json>
//       需要后端已经启动、并且配置了大模型；脚本会注册 5 个临时求职者账号，跑完自动删除。会消耗大模型额度（10 次推荐调用）。
import { spawnSync } from 'node:child_process';
import fs from 'node:fs';

const BASE = process.env.BASE || 'http://127.0.0.1:8080/api';
const OUT = process.argv[2];
if (!OUT) {
    console.error('用法：node recall-eval.mjs <输出.json>');
    process.exit(2);
}
const TAG = 'rc' + Math.random().toString(36).slice(2, 8);
const PASSWORD = 'Smoke123456';

const PROFILES = {
    frontend: [
        '姓名: 对照前端', '城市: 上海', '学历: 本科', '院校: 示例大学', '专业: 软件工程', '3年工作经验',
        '专业技能: Vue, React, JavaScript, TypeScript, HTML5, CSS3, Webpack, uni-app',
        '工作经历: 某互联网公司 前端开发工程师，负责中后台系统的 Vue 开发和组件库维护。',
    ].join('\n'),
    java: [
        '姓名: 对照后端', '城市: 杭州', '学历: 本科', '院校: 示例大学', '专业: 计算机科学', '4年工作经验',
        '专业技能: Java, Spring Boot, Spring Cloud, MySQL, Redis, MyBatis, 微服务, Nacos',
        '工作经历: 某科技公司 Java开发工程师，负责订单服务的微服务开发。',
    ].join('\n'),
    test: [
        '姓名: 对照测试', '城市: 北京', '学历: 本科', '院校: 示例大学', '专业: 软件工程', '2年工作经验',
        '专业技能: Python, Selenium, Pytest, JMeter, 接口自动化, 性能测试, CI/CD',
        '工作经历: 某金融公司 测试工程师，负责接口自动化测试框架的搭建。',
    ].join('\n'),
    algo: [
        '姓名: 对照算法', '城市: 深圳', '学历: 硕士', '院校: 示例大学', '专业: 人工智能', '2年工作经验',
        '专业技能: Python, PyTorch, 机器学习, 深度学习, NLP, SQL, Linux',
        '工作经历: 某AI公司 算法工程师，负责文本分类模型的训练和上线。',
    ].join('\n'),
    mixed: [
        '姓名: 对照混合', '城市: 深圳', '手机: 13900000105', '学历: 本科', '院校: 示例大学', '专业: 软件工程', '3年工作经验',
        '专业技能: JS, springboot, MySql, K8s, 机器学习, Golang',
        '工作经历: 某公司 后端开发，负责订单服务。',
    ].join('\n'),
};

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));
const usernames = [];

async function api(token, method, urlPath, body) {
    const headers = {};
    if (token) headers.Authorization = 'Bearer ' + token;
    let payload;
    if (body instanceof FormData) {
        payload = body;
    } else if (body !== undefined) {
        headers['Content-Type'] = 'application/json';
        payload = JSON.stringify(body);
    }
    const res = await fetch(BASE + urlPath, { method, headers, body: payload, signal: AbortSignal.timeout(180000) });
    let json = null;
    try {
        json = await res.json();
    } catch {
        // 非 JSON 响应按空处理
    }
    return { http: res.status, code: json?.code, message: json?.message, data: json?.data };
}

const results = { tag: TAG, at: new Date().toISOString(), profiles: {} };
for (const [key, text] of Object.entries(PROFILES)) {
    const username = `${TAG}_${key}`;
    usernames.push(username);
    const reg = await api(null, 'POST', '/user/auth/register/seeker', { username, password: PASSWORD, nickname: '对照' + key });
    const token = reg.data?.token;
    if (!token) {
        results.profiles[key] = { error: '注册失败 ' + JSON.stringify(reg).slice(0, 200) };
        continue;
    }
    const form = new FormData();
    form.append('file', new Blob([text], { type: 'text/plain' }), 'resume.txt');
    const up = await api(token, 'POST', '/biz/resumes/upload', form);
    let skills = [];
    for (let i = 0; i < 40 && up.data?.id; i++) {
        const detail = await api(token, 'GET', `/biz/resumes/detail/${up.data.id}`);
        if (detail.data?.status === 'PARSED' && detail.data?.parsedJson) {
            try {
                skills = JSON.parse(detail.data.parsedJson).skills || [];
            } catch {
                // 解析结果不是 JSON 时按没有技能算
            }
            break;
        }
        await sleep(500);
    }
    const runs = [];
    for (let r = 0; r < 2; r++) {
        const start = Date.now();
        const rec = await api(token, 'GET', '/biz/jobs/recommend');
        runs.push({
            ms: Date.now() - start,
            code: rec.code,
            items: (rec.data?.items || []).map((it) => ({ jobId: it.jobId, title: it.title, score: it.score, reason: it.reason })),
            aiMeta: rec.data?.aiMeta || null,
            recall: rec.data?.recall || null,
        });
        await sleep(400);
    }
    results.profiles[key] = { skills, runs };
    console.log(`${key}: 技能 ${skills.length} 项，两次推荐 ${runs.map((r) => `${r.items.length} 个 / ${r.ms} ms / 输入 ${r.aiMeta?.promptTokens ?? '-'} token`).join('；')}`);
}

// 清理本次创建的账号及其数据
const names = usernames.map((u) => `'${u}'`).join(',');
const byUser = `SELECT id FROM sys_user WHERE username IN (${names})`;
const sql = [
    'SET FOREIGN_KEY_CHECKS = 0;',
    `DELETE FROM ai_call_log WHERE user_id IN (${byUser});`,
    `DELETE FROM notification WHERE user_id IN (${byUser});`,
    `DELETE FROM resume WHERE seeker_id IN (${byUser});`,
    `DELETE FROM seeker_profile WHERE user_id IN (${byUser});`,
    `DELETE FROM sys_user WHERE username IN (${names});`,
    'SET FOREIGN_KEY_CHECKS = 1;',
].join('\n');
const clean = spawnSync(process.env.MYSQL_BIN || 'mysql',
    ['-u', process.env.DB_USER || 'root', '--default-character-set=utf8mb4', '--batch', '--skip-column-names', process.env.DB_NAME || 'smart_recruit'],
    { input: sql, encoding: 'utf8', env: { ...process.env, MYSQL_PWD: process.env.DB_PASSWORD || '123456' } });
console.log(clean.status === 0 ? `[清理] 已删除 ${usernames.length} 个对照账号` : `[清理] 失败：${(clean.stderr || '').slice(0, 200)}`);
fs.writeFileSync(OUT, JSON.stringify(results, null, 1), 'utf8');
console.log('已写入 ' + OUT);
