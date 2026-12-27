// 从本地库导出几条真实数据，作为浏览器预览的假数据（fixtures.json 已经导出好，演示数据变了才需要重跑）。
// 用法：node dump-fixtures.mjs   （需要本机 MySQL 里的 smart_recruit 库；
//       可用环境变量 MYSQL_BIN / DB_USER / DB_PASSWORD / DB_NAME 指定，和 smoke-test.mjs 一致）
import { execFileSync } from 'node:child_process';
import { writeFileSync } from 'node:fs';
import { join, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const mysql = process.env.MYSQL_BIN || 'D:/MySQL/MySQL Server 8.0/bin/mysql.exe';
const DB_USER = process.env.DB_USER || 'root';
const DB_NAME = process.env.DB_NAME || 'smart_recruit';
const DB_PASSWORD = process.env.DB_PASSWORD || '123456';

function query(sql) {
    const out = execFileSync(mysql, [
        '-u', DB_USER, '--default-character-set=utf8mb4', '--batch', '--raw', '--skip-column-names', DB_NAME, '-e', sql
    ], { env: { ...process.env, MYSQL_PWD: DB_PASSWORD }, encoding: 'utf8', maxBuffer: 64 * 1024 * 1024 });
    const line = out.trim().split('\n')[0];
    return JSON.parse(line);
}

// 列里的 JSON 文本（如 highlights_json）统一成数组 / 对象；LocalDateTime 统一成 ISO 串
function normalize(value) {
    if (value == null) return value;
    if (/^\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}(\.\d+)?$/.test(String(value))) return String(value).replace(' ', 'T').slice(0, 19);
    const s = String(value).trim();
    if (/^\[.*\]$/.test(s) || /^\{.*\}$/.test(s)) {
        try { return JSON.parse(s); } catch (e) { return value; }
    }
    return value;
}

const row = (alias, fields) => 'JSON_OBJECT(' + Object.entries(fields).map(([key, column]) => `'${key}', ${alias}.${column}`).join(',') + ')';

const jobObject = row('j', {
    id: 'id', companyId: 'company_id', hrUserId: 'hr_user_id', title: 'title', category: 'category', city: 'city',
    salaryMin: 'salary_min', salaryMax: 'salary_max', jobType: 'job_type', educationReq: 'education_req',
    experienceReq: 'experience_req', headcount: 'headcount', skills: 'skills', description: 'description',
    requirements: 'requirements', highlights: 'highlights_json', keywords: 'keywords_json', lookingFor: 'looking_for',
    responsibilities: 'responsibilities_json', detailSource: 'detail_source', status: 'status', viewCount: 'view_count',
    createdAt: 'created_at'
}).replace(/\)$/, ',' + Object.entries({
    companyName: 'name', companyIndustry: 'industry', companyScale: 'scale', companyCity: 'city',
    companyAddress: 'address', companyDescription: 'description'
}).map(([key, column]) => `'${key}', c.${column}`).join(',') + ')');

const jobs = query(`select JSON_ARRAYAGG(${jobObject}) from job j join company c on c.id = j.company_id
   where j.status = 'PUBLISHED' and j.looking_for is not null and j.id in (select max(id) from job where status='PUBLISHED' and looking_for is not null group by company_id)
   or j.id in (select min(id) from job where status='PUBLISHED' and looking_for is not null group by company_id)`);

const companies = query(`select JSON_ARRAYAGG(${row('c', {
    id: 'id', name: 'name', industry: 'industry', scale: 'scale', city: 'city', address: 'address', website: 'website',
    description: 'description', createdAt: 'created_at'
})}) from company c`);

const users = query(`select JSON_ARRAYAGG(${row('u', {
    id: 'id', username: 'username', role: 'role', nickname: 'nickname', phone: 'phone', email: 'email', status: 'status', createdAt: 'created_at'
})}) from sys_user u where u.username in ('seeker01','seeker02','hr01','hr02','admin','hr03')`);

const seekers = query(`select JSON_ARRAYAGG(${row('p', {
    userId: 'user_id', realName: 'real_name', gender: 'gender', city: 'city', education: 'education', school: 'school',
    major: 'major', workYears: 'work_years', skills: 'skills', selfIntro: 'self_intro'
})}) from seeker_profile p where p.user_id in (select id from sys_user where username in ('seeker01','seeker02'))`);

const resumes = query(`select JSON_ARRAYAGG(JSON_OBJECT('id', r.id, 'seekerId', r.seeker_id, 'fileName', r.file_name, 'fileType', r.file_type,
    'rawText', r.raw_text, 'parsedJson', r.parsed_json, 'parseSource', r.parse_source, 'status', r.status, 'isDefault', r.is_default, 'createdAt', r.created_at))
    from resume r where r.seeker_id in (select id from sys_user where username in ('seeker01'))`);

const applications = query(`select JSON_ARRAYAGG(JSON_OBJECT('id', a.id, 'jobId', a.job_id, 'seekerId', a.seeker_id, 'hrUserId', a.hr_user_id,
    'resumeId', a.resume_id, 'status', a.status, 'matchScore', a.match_score, 'matchSummary', a.match_summary, 'matchSource', a.match_source,
    'coverLetter', a.cover_letter, 'createdAt', a.created_at, 'jobTitle', j.title, 'jobCity', j.city, 'salaryMin', j.salary_min, 'salaryMax', j.salary_max,
    'companyName', c.name, 'jobSkills', j.skills, 'jobCategory', j.category, 'resumeFileName', r.file_name, 'parsedJson', r.parsed_json, 'rawText', r.raw_text))
    from application a join job j on j.id = a.job_id join company c on c.id = j.company_id left join resume r on r.id = a.resume_id
    where a.id in (select max(id) from application group by status)`);

const interviews = query(`select JSON_ARRAYAGG(JSON_OBJECT('id', i.id, 'applicationId', i.application_id, 'jobId', i.job_id, 'seekerId', i.seeker_id,
    'hrUserId', i.hr_user_id, 'interviewTime', i.interview_time, 'type', i.type, 'location', i.location, 'status', i.status, 'remark', i.remark, 'createdAt', i.created_at))
    from interview i where i.id in (select max(id) from interview group by status)`);

const questions = query(`select JSON_ARRAYAGG(${row('q', {
    id: 'id', applicationId: 'application_id', category: 'category', content: 'content', referenceAnswer: 'reference_answer', sort: 'sort', source: 'source'
})}) from interview_question q join (select application_id from interview_question group by application_id order by count(*) desc limit 2) t on t.application_id = q.application_id`);

const evaluations = query(`select JSON_ARRAYAGG(JSON_OBJECT('id', e.id, 'interviewId', e.interview_id, 'applicationId', e.application_id, 'overallScore', e.overall_score,
    'suggestion', e.suggestion, 'summary', e.summary, 'dimensions', e.dimensions_json, 'reasons', e.reasons_json, 'evidence', e.evidence_json, 'source', e.source, 'createdAt', e.created_at))
    from interview_evaluation e where e.id in (select max(id) from interview_evaluation group by source)`);

const notifications = query(`select JSON_ARRAYAGG(${row('n', {
    id: 'id', userId: 'user_id', title: 'title', content: 'content', type: 'type', isRead: 'is_read', createdAt: 'created_at'
})}) from notification n`);

const talents = query(`select JSON_ARRAYAGG(JSON_OBJECT('id', t.id, 'hrUserId', t.hr_user_id, 'seekerId', t.seeker_id, 'resumeId', t.resume_id, 'tags', t.tags, 'note', t.note,
    'createdAt', t.created_at, 'realName', p.real_name, 'education', p.education, 'school', p.school, 'city', p.city, 'workYears', p.work_years,
    'seekerSkills', p.skills)) from talent_pool t left join seeker_profile p on p.user_id = t.seeker_id`);

const walk = (value) => {
    if (Array.isArray(value)) return value.map(walk);
    if (value && typeof value === 'object') {
        const out = {};
        for (const [k, v] of Object.entries(value)) out[k] = walk(normalize(v));
        return out;
    }
    return normalize(value);
};

const data = walk({ jobs, companies, users, seekers, resumes, applications, interviews, questions, evaluations, notifications, talents });
writeFileSync(join(here, 'fixtures.json'), JSON.stringify(data, null, 1), 'utf8');
for (const [key, list] of Object.entries(data)) console.log(key, Array.isArray(list) ? list.length : list);
