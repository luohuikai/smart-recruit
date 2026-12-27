// 浏览器预览用的假接口。岗位、企业、简历等真实数据来自 dump-fixtures.mjs 的导出，
// 投递、面试、评价这些派生数据按后端的返回格式手写。
import fx from './fixtures.js';

const params = new URLSearchParams(location.search);
// s：normal 大模型结果；rule 未配置大模型（本地规则结果）；old 旧数据（没有来源标记）；empty 空列表；error 智能体接口报错
export const scenario = params.get('s') || 'normal';
const DELAY = params.has('delay') ? Number(params.get('delay')) : 300;
const EMPTY = scenario === 'empty';

const clone = (value) => value === undefined ? value : JSON.parse(JSON.stringify(value));
const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));
const pad = (n) => String(n).padStart(2, '0');
const iso = (date) => `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}T${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`;
const ago = (minutes) => iso(new Date(Date.now() - minutes * 60000));
const list = (items, page, size) => {
    const p = Number(page) || 1;
    const s = Number(size) || items.length;
    return { records: items.slice((p - 1) * s, p * s), total: items.length, page: p, size: s };
};
const fail = (message) => { throw new Error(message || '请求失败'); };

// 智能体结果的来源标记
const aiMeta = () => scenario === 'rule' ? { source: 'RULE', fallbackReason: 'NOT_CONFIGURED' } : { source: 'MODEL', model: 'glm-5.2' };
const src = () => scenario === 'rule' ? 'RULE' : scenario === 'old' ? null : 'MODEL';

// ---------------------------------------------------------------- 数据
const companies = fx.companies;
const users = fx.users;
const user = (name) => users.find((u) => u.username === name);

const jobs = fx.jobs.map((job) => ({ ...job, applied: job.id === 1 }));

// 规则模式下岗位介绍只按句子拆分了职责；旧数据没有来源标记
function decorateJob(job) {
    if (scenario === 'rule') {
        return {
            ...job, highlights: null, keywords: null, lookingFor: null, detailSource: 'RULE',
            responsibilities: String(job.description || '').split(/[;；\n]/).map((s) => s.trim()).filter(Boolean)
        };
    }
    if (scenario === 'old') return { ...job, detailSource: null };
    return job;
}

const extraJobs = [
    { id: 900, companyId: 1, hrUserId: 2, title: '前端开发工程师（React）', category: '前端开发', city: '杭州', salaryMin: 15, salaryMax: 25, jobType: '全职', educationReq: '本科', experienceReq: '1-3年', headcount: 2, skills: 'React,TypeScript,Webpack', description: '', requirements: '', status: 'DRAFT', viewCount: 0, createdAt: ago(60 * 30), companyName: '星辰科技有限公司' },
    { id: 901, companyId: 1, hrUserId: 2, title: '测试开发工程师', category: '测试', city: '杭州', salaryMin: 12, salaryMax: 18, jobType: '全职', educationReq: '本科', experienceReq: '1-3年', headcount: 1, skills: 'Java,Selenium,JMeter', description: '', requirements: '', status: 'CLOSED', viewCount: 44, createdAt: '2026-11-02T10:00:00', companyName: '星辰科技有限公司' },
    { id: 902, companyId: 1, hrUserId: 2, title: 'Java 开发实习生', category: '后端开发', city: '杭州', salaryMin: 3, salaryMax: 5, jobType: '实习', educationReq: '本科', experienceReq: '不限', headcount: 5, skills: 'Java,Spring Boot,MySQL', description: '', requirements: '', status: 'PUBLISHED', viewCount: 210, createdAt: '2026-12-10T09:30:00', companyName: '星辰科技有限公司' }
];
const allJobs = jobs.concat(extraJobs.map((job) => ({ ...job, highlights: [], keywords: [], responsibilities: [] })));
const findJob = (id) => allJobs.find((job) => job.id === Number(id)) || jobs[0];

const seeker = fx.seekers.find((p) => p.userId === user('seeker01').id);
const seekerApps = [
    { id: 501, jobId: 1, jobTitle: findJob(1).title, companyName: '星辰科技有限公司', jobCity: '杭州', salaryMin: 12, salaryMax: 20, status: 'INTERVIEWING', matchScore: 86, matchSource: src() ?? 'MODEL', coverLetter: '两年 Java 后端经验，做过招聘系统的岗位与推荐模块，对贵司的招聘 SaaS 方向很感兴趣，希望能有机会进一步沟通。', createdAt: '2026-12-24T10:00:12' },
    { id: 502, jobId: 5, jobTitle: findJob(5).title, companyName: '云启网络技术有限公司', jobCity: '上海', salaryMin: 18, salaryMax: 30, status: 'OFFER', matchScore: 91, matchSource: 'MODEL', coverLetter: '', createdAt: '2026-12-18T09:12:40' },
    { id: 503, jobId: 21, jobTitle: findJob(21).title, companyName: '深蓝云科技有限公司', jobCity: '深圳', salaryMin: 15, salaryMax: 25, status: 'VIEWED', matchScore: 74, matchSource: 'RULE', coverLetter: '', createdAt: '2026-12-15T20:03:11' },
    { id: 504, jobId: 38, jobTitle: findJob(38).title, companyName: '极客互动娱乐有限公司', jobCity: '广州', salaryMin: 15, salaryMax: 25, status: 'REJECTED', matchScore: 58, matchSource: src() ?? 'MODEL', coverLetter: '', createdAt: '2026-12-10T11:20:05' },
    { id: 505, jobId: 47, jobTitle: findJob(47).title, companyName: '芯联智控科技有限公司', jobCity: '成都', salaryMin: 15, salaryMax: 28, status: 'SUBMITTED', matchScore: null, matchSource: null, coverLetter: '', createdAt: ago(2) },
    { id: 506, jobId: 455, jobTitle: findJob(455).title, companyName: '深蓝云科技有限公司', jobCity: '杭州', salaryMin: 5, salaryMax: 8, status: 'WITHDRAWN', matchScore: 61, matchSource: 'RULE', coverLetter: '', createdAt: '2026-11-30T15:40:00' }
];
if (scenario === 'old') seekerApps.forEach((a) => { a.matchSource = null; });

const seekerInterviews = [
    { id: 701, applicationId: 501, jobId: 1, jobTitle: findJob(1).title, companyName: '星辰科技有限公司', hrName: '张招聘', status: 'SCHEDULED', interviewTime: '2026-12-28T14:00:00', type: 'ONLINE', location: '腾讯会议 123-456-789', remark: '请提前 10 分钟进入会议室' },
    { id: 702, applicationId: 502, jobId: 5, jobTitle: findJob(5).title, companyName: '云启网络技术有限公司', hrName: '李敏', status: 'COMPLETED', interviewTime: '2026-12-21T10:00:00', type: 'OFFLINE', location: '上海市浦东新区张江路 88 号 5 楼', remark: '' },
    { id: 703, applicationId: 503, jobId: 21, jobTitle: findJob(21).title, companyName: '深蓝云科技有限公司', hrName: '周航', status: 'CANCELLED', interviewTime: '2026-12-19T15:30:00', type: 'ONLINE', location: '飞书会议 888-111-22', remark: '' }
];

const seekerNotices = [
    { id: 11, title: '投递状态更新', content: '您投递的岗位「Java后端开发工程师」状态更新为：面试中。', type: 'APPLICATION', isRead: 0, createdAt: ago(90) },
    { id: 12, title: '面试邀请', content: '您投递的岗位「Java后端开发工程师」已安排线上面试，时间：2026-12-28 14:00，地点/链接：腾讯会议 123-456-789，请准时参加。', type: 'INTERVIEW', isRead: 0, createdAt: ago(85) },
    { id: 13, title: '面试评价已生成', content: '您应聘的岗位「算法工程师(NLP方向)」面试评价已完成，HR 将尽快与您沟通后续安排。', type: 'EVALUATION', isRead: 1, createdAt: '2026-12-21T11:02:00' },
    { id: 14, title: '录用通知', content: '恭喜！您应聘的岗位「算法工程师(NLP方向)」已向您发出录用意向，请留意 HR 的联系。', type: 'SYSTEM', isRead: 1, createdAt: '2026-12-19T16:20:00' }
];

const resumes = fx.resumes.concat([
    { id: 2, fileName: '王小明-个人简历.pdf', fileType: 'pdf', status: 'PENDING', parseSource: null, isDefault: 0, createdAt: ago(5), rawText: '', parsedJson: null },
    { id: 3, fileName: '简历终稿.docx', fileType: 'docx', status: 'FAILED', parseSource: null, isDefault: 0, createdAt: '2026-12-02T09:00:00', rawText: '', parsedJson: null }
]);
if (scenario === 'rule') { resumes[0].parseSource = 'RULE'; }

// HR 一侧（hr01，星辰科技）
const candidates = [
    { id: 601, jobId: 1, jobTitle: findJob(1).title, seekerId: seeker.userId, resumeId: 1, status: 'INTERVIEWING', realName: seeker.realName, seekerName: seeker.realName, education: seeker.education, school: seeker.school, major: seeker.major, seekerCity: seeker.city, workYears: seeker.workYears, seekerPhone: '13812345678', seekerEmail: 'wangxm@example.com', seekerSkills: seeker.skills, selfIntro: seeker.selfIntro, coverLetter: seekerApps[0].coverLetter, matchScore: 86, matchSource: src() ?? 'MODEL', matchSummary: 'Java、Spring Boot、MySQL、Redis 与岗位要求重合，做过招聘类系统；Spring Cloud 的实际落地经验不足。', parsedJson: fx.resumes[0].parsedJson, resumeFileName: fx.resumes[0].fileName, rawText: fx.resumes[0].rawText, createdAt: '2026-12-24T10:00:12' },
    { id: 602, jobId: 1, jobTitle: findJob(1).title, seekerId: 201, resumeId: 11, status: 'SUBMITTED', realName: '刘雨欣', seekerName: '刘雨欣', education: '硕士', school: '复旦大学', major: '软件工程', seekerCity: '上海', workYears: 3, seekerPhone: '13900002011', seekerEmail: 'liuyx@example.com', seekerSkills: 'Java,Spring Boot,MySQL,Kafka', selfIntro: '三年后端经验，做过交易系统。', coverLetter: '', matchScore: 79, matchSource: 'MODEL', matchSummary: '技能基本吻合，缺少微服务经验。', parsedJson: { education: '硕士', school: '复旦大学', skills: ['Java', 'Spring Boot', 'MySQL', 'Kafka'], summary: '三年后端开发经验' }, resumeFileName: '简历-刘雨欣.pdf', rawText: '刘雨欣，复旦大学软件工程硕士……', createdAt: ago(45) },
    { id: 603, jobId: 458, jobTitle: findJob(458).title, seekerId: 202, resumeId: 12, status: 'VIEWED', realName: '陈志远', seekerName: '陈志远', education: '博士', school: '清华大学', major: '计算机科学与技术', seekerCity: '北京', workYears: 10, seekerPhone: '13900002012', seekerEmail: 'chenzy@example.com', seekerSkills: '微服务,分布式系统,技术管理,大模型', selfIntro: '十年经验，带过 30 人团队。', coverLetter: '', matchScore: 91, matchSource: 'MODEL', matchSummary: '技术管理与大模型落地经验都很匹配。', parsedJson: { education: '博士', school: '清华大学', skills: ['微服务', '分布式系统', '技术管理'], summary: '十年经验' }, resumeFileName: '简历-陈志远.pdf', rawText: '陈志远……', createdAt: '2026-12-20T09:00:00' },
    { id: 604, jobId: 1, jobTitle: findJob(1).title, seekerId: 203, resumeId: 13, status: 'OFFER', realName: '赵子涵', seekerName: '赵子涵', education: '本科', school: '浙江大学', major: '软件工程', seekerCity: '杭州', workYears: 2, seekerPhone: '13900002013', seekerEmail: 'zhaozh@example.com', seekerSkills: 'Java,Spring Cloud,MySQL,Redis', selfIntro: '', coverLetter: '', matchScore: 88, matchSource: 'MODEL', matchSummary: '技能全部吻合。', parsedJson: { education: '本科', school: '浙江大学', skills: ['Java', 'Spring Cloud', 'MySQL'] }, resumeFileName: '简历-赵子涵.pdf', rawText: '赵子涵……', createdAt: '2026-12-12T09:00:00' },
    { id: 605, jobId: 901, jobTitle: '测试开发工程师', seekerId: 204, resumeId: 14, status: 'REJECTED', realName: '孙浩然', seekerName: '孙浩然', education: '本科', school: '南京大学', major: '计算机科学与技术', seekerCity: '南京', workYears: 1, seekerPhone: '13900002014', seekerEmail: 'sunhr@example.com', seekerSkills: 'Python,Selenium', selfIntro: '', coverLetter: '', matchScore: 62, matchSource: 'RULE', matchSummary: '技能与岗位要求重合度一般。', parsedJson: null, resumeFileName: '简历-孙浩然.docx', rawText: '孙浩然……', createdAt: '2026-12-08T09:00:00' },
    { id: 606, jobId: 1, jobTitle: findJob(1).title, seekerId: 205, resumeId: 15, status: 'SUBMITTED', realName: '李嘉懿', seekerName: '李嘉懿', education: '本科', school: '浙江工业大学', major: '软件工程', seekerCity: '杭州', workYears: 1, seekerPhone: '13900002015', seekerEmail: 'lijy@example.com', seekerSkills: 'Java,MySQL', selfIntro: '', coverLetter: '应届生，学习能力强。', matchScore: null, matchSource: null, matchSummary: null, parsedJson: { education: '本科', school: '浙江工业大学', skills: ['Java', 'MySQL'] }, resumeFileName: '简历-李嘉懿.pdf', rawText: '李嘉懿……', createdAt: ago(1) },
    { id: 607, jobId: 902, jobTitle: 'Java 开发实习生', seekerId: 206, resumeId: 16, status: 'WITHDRAWN', realName: '周佳琪', seekerName: '周佳琪', education: '本科', school: '杭州电子科技大学', major: '计算机科学与技术', seekerCity: '杭州', workYears: 0, seekerPhone: '13900002016', seekerEmail: 'zhoujq@example.com', seekerSkills: 'Java,Spring Boot', selfIntro: '', coverLetter: '', matchScore: 70, matchSource: 'MODEL', matchSummary: '技能基本吻合。', parsedJson: null, resumeFileName: '简历-周佳琪.pdf', rawText: '周佳琪……', createdAt: '2026-12-03T09:00:00' },
    { id: 608, jobId: 458, jobTitle: findJob(458).title, seekerId: 207, resumeId: 17, status: 'REJECTED', realName: '吴俊杰', seekerName: '吴俊杰', education: '本科', school: '苏州大学', major: '信息管理', seekerCity: '苏州', workYears: 4, seekerPhone: '13900002017', seekerEmail: 'wujj@example.com', seekerSkills: '项目管理,PMP', selfIntro: '', coverLetter: '', matchScore: 55, matchSource: 'RULE', matchSummary: '方向不一致。', parsedJson: null, resumeFileName: '简历-吴俊杰.pdf', rawText: '吴俊杰……', createdAt: '2026-11-28T09:00:00' }
];
if (scenario === 'old') candidates.forEach((a) => { a.matchSource = null; });

const modelQuestions = [
    { category: '技术基础', content: 'Spring Boot 的自动装配是怎么实现的？如果要自己写一个 Starter，需要哪些步骤？', referenceAnswer: '考察 @EnableAutoConfiguration、spring.factories / AutoConfiguration.imports 的加载机制，以及条件注解的使用；Starter 需要配置类、条件装配和依赖引入。' },
    { category: '技术基础', content: 'Redis 在你的项目里承担了哪些角色？缓存与数据库的一致性你是怎么保证的？', referenceAnswer: '考察缓存读写策略（Cache Aside）、先更新数据库再删缓存、延迟双删，以及穿透、击穿、雪崩的应对。' },
    { category: '项目经验', content: '你提到优化过岗位列表的慢查询，能具体讲讲是怎么定位问题、最终把耗时降下来的吗？', referenceAnswer: '考察是否真实做过：是否用到执行计划（EXPLAIN）、联合索引的最左前缀、覆盖索引，以及优化前后的量化数据。' },
    { category: '情景应对', content: '上线后接口偶发超时，监控上只有零星的 P99 抖动，你会怎么排查？', referenceAnswer: '考察排查思路：链路追踪定位慢在哪一层、看 GC 与连接池、是否是锁竞争或慢 SQL，以及灰度复现和降级预案。' },
    { category: '综合素质', content: '如果和你合作的同事总在临近上线时改需求，你会怎么处理？', referenceAnswer: '考察沟通方式与边界感：先对齐变更原因与影响范围，推动走变更流程，必要时升级到项目负责人。' }
];
const ruleQuestions = fx.questions.filter((q) => q.applicationId === fx.questions[0].applicationId).map((q) => ({ ...q }));
const questionsFor = (applicationId) => (scenario === 'rule' || scenario === 'old' ? ruleQuestions : modelQuestions)
    .map((q, i) => ({ id: 100 + i, applicationId: Number(applicationId), sort: i + 1, category: q.category, content: q.content, referenceAnswer: q.referenceAnswer, source: scenario === 'old' ? null : src() }));

const chatLines = [
    { role: 'SYSTEM', action: 'open', content: '文字面试开始，共 5 道题。请结合自己的真实经历作答，面试官会根据你的回答决定是否追问。' },
    { role: 'INTERVIEWER', action: 'ask', questionNo: 1, model: '你好，我是今天的面试官。先请你介绍一下你在招聘系统里负责的岗位模块：你承担了哪些工作，遇到的最大技术难点是什么？', rule: '请谈谈你对「Spring Boot」的理解，并结合项目说明你的实际使用经验。' },
    { role: 'CANDIDATE', action: 'answer', questionNo: 1, content: '我负责岗位的发布、上下架和检索。最大的难点是岗位列表的慢查询，我给关键字段加了联合索引，并把首页列表改成缓存优先，接口耗时从 800ms 降到了 120ms。' },
    { role: 'INTERVIEWER', action: 'probe', questionNo: 1, model: '你提到用了缓存，缓存和数据库的一致性是怎么保证的？如果出现缓存击穿，你会怎么处理？', rule: '在使用「Spring Boot」的过程中，你遇到过哪些典型问题？是如何排查和解决的？' },
    { role: 'CANDIDATE', action: 'answer', questionNo: 1, content: '更新岗位时先写数据库再删缓存，并用互斥锁和逻辑过期来防止击穿。' },
    { role: 'INTERVIEWER', action: 'ask', questionNo: 2, model: '第二题：Spring Boot 自动装配的原理是什么？如果要自己写一个 Starter，需要哪些步骤？', rule: '请谈谈你对「MySQL」的理解，并结合项目说明你的实际使用经验。' }
];
function buildChat(applicationId) {
    let id = 0;
    const messages = chatLines.map((line) => {
        if (line.role === 'INTERVIEWER') return { id: ++id, role: line.role, action: line.action, questionNo: line.questionNo, content: scenario === 'rule' ? line.rule : line.model, source: src(), createdAt: ago(10 - id) };
        return { id: ++id, ...line, source: null, createdAt: ago(10 - id) };
    });
    return { applicationId, status: 'ACTIVE', source: src(), sessionNo: 1, current: 2, questionCount: 5, probes: 1, turns: messages.filter((m) => m.role !== 'SYSTEM').length, messages };
}
const chats = { 501: buildChat(501), 601: buildChat(601) };
// 面试记录里带着这条投递现在的状态：页面据此判断“完成面试”点了没有
const appStatus = (applicationId) => (seekerApps.find((a) => a.id === Number(applicationId)) || {}).status || 'SUBMITTED';
const withStatus = (chat) => (chat ? { ...chat, applicationStatus: appStatus(chat.applicationId) } : chat);
// 面试官这一轮正在生成的话：send 等待期间 streaming 接口按时间给出“在想 → 已经说出来一部分”
const streams = {};

function traceOf() {
    const rule = scenario === 'rule';
    const old = scenario === 'old';
    const meta = { model: old ? null : 'glm-5.2', at: old ? null : '2026-12-24 10:00:12' };
    return {
        applicationId: 601,
        steps: [
            { purpose: 'PARSE_RESUME', name: '简历解析', does: '读简历原文，整理成只有事实的候选人档案', handsTo: '档案交给 人岗匹配、面试出题、AI 面试官', output: '从简历原文里解析出 7 项技能：Java、Spring Boot、Spring Cloud、MySQL、Redis、Vue 等', runs: old ? 0 : 1, ruleRuns: rule ? 1 : 0, source: src(), ...meta, latencyMs: rule ? 8 : 2140, promptTokens: rule ? null : 1520, completionTokens: rule ? null : 236, fallbackReason: rule ? 'NOT_CONFIGURED' : null },
            { purpose: 'MATCH', name: '人岗匹配', does: '读档案和岗位要求，给出匹配分、优势和差距', handsTo: '匹配分回写到投递，HR 按它排序', output: '匹配分 86：Java、Spring Boot、MySQL、Redis 与岗位要求重合，做过招聘类系统；Spring Cloud 的实际落地经验不足', runs: old ? 0 : 1, ruleRuns: rule ? 1 : 0, source: src(), ...meta, latencyMs: rule ? 5 : 3180, promptTokens: rule ? null : 980, completionTokens: rule ? null : 184, fallbackReason: rule ? 'NOT_CONFIGURED' : null },
            { purpose: 'QUESTIONS', name: '面试出题', does: '读档案和岗位要求，定下面试的题目计划和参考答案', handsTo: '题目计划交给 AI 面试官和面试评价', output: rule ? '生成了 5 道题（技术基础 2、项目经验 1、情景应对 1、综合素质 1）' : '生成了 5 道题（技术基础 2、项目经验 1、情景应对 1、综合素质 1）', runs: old ? 0 : 2, ruleRuns: rule ? 2 : 1, source: src(), ...meta, latencyMs: rule ? 9 : 4920, promptTokens: rule ? null : 2210, completionTokens: rule ? null : 640, fallbackReason: rule ? 'NOT_CONFIGURED' : 'MODEL_TIMEOUT' },
            { purpose: 'INTERVIEW_CHAT', name: 'AI 面试官', does: '按题目计划逐题提问，看回答决定追问还是下一题', handsTo: '每一轮的问答都存下来，交给面试评价', output: '面试官提问 3 轮，其中追问 1 次，候选人回答 2 次', runs: old ? 0 : 6, ruleRuns: 0, source: src(), ...meta, latencyMs: rule ? 4 : 8350, promptTokens: rule ? null : 4460, completionTokens: rule ? null : 512, fallbackReason: null },
            { purpose: 'EVALUATE', name: '面试评价', does: '逐题对照参考答案核对问答记录，按固定权重算总分', handsTo: '分数和逐条依据存进面试评价', output: '还没有生成面试评价', runs: 0, ruleRuns: 0, source: null }
        ]
    };
}

const modelEvaluation = {
    id: 1, interviewId: 702, applicationId: 603, overallScore: 78, suggestion: '建议复试',
    summary: '候选人技术视野开阔，对分布式系统与大模型落地有深入理解，项目经历真实可信；在团队管理经验的表述上偏概括，建议在复试中进一步追问。',
    dimensions: { '专业技能': 84, '岗位匹配': 76, '逻辑思维': 80, '沟通表达': 72 },
    reasons: {
        '专业技能': '对微服务治理、向量检索和大模型调用链路的回答准确，能给出具体数据',
        '岗位匹配': '有技术方案主导经验，但带团队的规模偏小，战略规划讲得少',
        '逻辑思维': '回答结构清晰，先给结论再讲依据',
        '沟通表达': '部分回答偏长，重点不够突出'
    },
    evidence: [
        { index: 1, relevance: 'on_topic', flags: [], comment: '围绕高并发场景给出限流、降级、熔断三层方案，与题目一致' },
        { index: 2, relevance: 'partial', flags: ['vague'], comment: '提到了团队协作，但没有说明具体做法' },
        { index: 3, relevance: 'off_topic', flags: ['short'], comment: '只回答了一句“不了解”，没有展开' }
    ],
    source: 'MODEL', createdAt: '2026-12-20T11:05:00'
};
const ruleEvaluation = {
    ...fx.evaluations[0], id: 1, interviewId: 702, applicationId: 603,
    dimensions: Object.fromEntries(Object.entries(fx.evaluations[0].dimensions || {}).map(([k, v]) => [k, v])),
    reasons: null, evidence: null, source: src()
};

const hrInterviews = [
    { id: 701, applicationId: 601, jobId: 1, realName: seeker.realName, seekerName: seeker.realName, jobTitle: findJob(1).title, companyName: '星辰科技有限公司', status: 'SCHEDULED', interviewTime: '2026-12-28T14:00:00', type: 'ONLINE', location: '腾讯会议 123-456-789', remark: '请提前 10 分钟进入会议室', seekerPhone: '13812345678', education: '本科', school: '浙江大学' },
    { id: 702, applicationId: 603, jobId: 458, realName: '陈志远', seekerName: '陈志远', jobTitle: findJob(458).title, companyName: '星辰科技有限公司', status: 'COMPLETED', interviewTime: '2026-12-20T10:00:00', type: 'OFFLINE', location: '杭州市西湖区文三路 100 号 3 楼会议室', remark: '技术面，请带上作品材料', seekerPhone: '13900002012', education: '博士', school: '清华大学' },
    { id: 703, applicationId: 604, realName: '赵子涵', seekerName: '赵子涵', jobTitle: findJob(1).title, companyName: '星辰科技有限公司', status: 'COMPLETED', interviewTime: '2026-12-15T15:00:00', type: 'ONLINE', location: '飞书会议 888-111-22', remark: '', seekerPhone: '13900002013', education: '本科', school: '浙江大学' },
    { id: 704, applicationId: 602, realName: '刘雨欣', seekerName: '刘雨欣', jobTitle: findJob(1).title, companyName: '星辰科技有限公司', status: 'CANCELLED', interviewTime: '2026-12-22T10:00:00', type: 'ONLINE', location: '', remark: '', seekerPhone: '13900002011', education: '硕士', school: '复旦大学' }
];
const evaluations = { 702: scenario === 'rule' || scenario === 'old' ? ruleEvaluation : modelEvaluation };

const talents = [
    { id: 1, realName: seeker.realName, seekerName: seeker.realName, education: '本科', school: '浙江大学', city: '杭州', workYears: 2, seekerPhone: '13812345678', seekerEmail: 'wangxm@example.com', seekerSkills: seeker.skills, tags: 'Java,后端,3年经验', note: '基础扎实，沟通清晰，暂无合适岗位，先放着', createdAt: '2026-12-23T15:37:51' },
    { id: 2, realName: '周子墨', seekerName: '周子墨', education: '硕士', school: '复旦大学', city: '上海', workYears: 4, seekerPhone: '13900002018', seekerEmail: 'zhouzm@example.com', seekerSkills: 'Go,Kubernetes,MySQL', tags: 'Go,基础架构', note: '', createdAt: '2026-12-12T10:00:00' },
    { id: 3, realName: '林清越', seekerName: '林清越', education: '本科', school: '南京大学', city: '南京', workYears: 1, seekerPhone: '13900002019', seekerEmail: 'linqy@example.com', seekerSkills: 'Python,数据挖掘', tags: '', note: '实习生，明年毕业，可以关注', createdAt: '2026-11-20T10:00:00' }
];

const hrNotices = [
    { id: 21, title: '收到新投递', content: '李嘉懿 投递了岗位「Java后端开发工程师」，匹配分计算中，请及时查看。', type: 'APPLICATION', isRead: 0, createdAt: ago(1) },
    { id: 22, title: '收到新投递', content: '刘雨欣 投递了岗位「Java后端开发工程师」，AI 匹配度 79 分，请及时查看。', type: 'APPLICATION', isRead: 0, createdAt: ago(45) },
    { id: 23, title: '投递状态更新', content: '王小明 投递的岗位「Java后端开发工程师」状态更新为：面试中。', type: 'APPLICATION', isRead: 1, createdAt: '2026-12-24T10:00:12' },
    { id: 24, title: '面试评价已生成', content: '陈志远 应聘岗位「技术总监」的面试评价已生成：78 分，建议复试。', type: 'EVALUATION', isRead: 1, createdAt: '2026-12-20T11:05:00' }
];

const adminUsers = users.concat([
    { id: 21, username: 'seeker88', role: 'SEEKER', nickname: '徐一诺', phone: '13700000088', email: 'xuyn@example.com', status: 1, createdAt: '2026-12-18T10:00:00' },
    { id: 22, username: 'hr04', role: 'HR', nickname: '郭远航', phone: '13700000004', email: 'guoyh@shenlan.com', status: 1, createdAt: '2026-12-18T10:00:00' },
    { id: 23, username: 'seeker66', role: 'SEEKER', nickname: '何静姝', phone: '13700000066', email: 'hejs@example.com', status: 0, createdAt: '2026-12-11T10:00:00' }
]);

const adminJobs = allJobs.map((job, i) => ({ ...job, status: i === 3 ? 'CLOSED' : i === 6 ? 'DRAFT' : job.status, hrName: '张招聘' }));
const adminCompanies = companies.map((c, i) => ({ ...c, hrName: user('hr01').nickname, jobCount: [71, 28, 58, 46, 81, 66][i] }));

const days = ['12-20', '12-21', '12-22', '12-23', '12-24', '12-25', '12-26'];
const hrStats = {
    publishedJobs: 3, closedJobs: 2, totalJobs: 6, totalApplications: 27, totalInterviews: 8, completedInterviews: 5,
    scheduledInterviews: 2, offerCount: 2, talentCount: talents.length,
    applicationStatusDist: [{ status: 'SUBMITTED', cnt: 9 }, { status: 'VIEWED', cnt: 6 }, { status: 'INTERVIEWING', cnt: 5 }, { status: 'OFFER', cnt: 2 }, { status: 'REJECTED', cnt: 5 }],
    applicationTrend: [3, 1, 4, 6, 2, 5, 6].map((cnt, i) => ({ label: days[i], cnt })),
    topJobs: [findJob(1).title, findJob(902).title, findJob(458).title, findJob(901).title, findJob(900).title].map((title, i) => ({ title, cnt: [12, 7, 4, 2, 1][i] }))
};
const adminStats = {
    totalUsers: 79, seekerCount: 72, hrCount: 6, companyCount: 6, totalJobs: 421, publishedJobs: 352,
    totalApplications: 144, totalInterviews: 34, totalTalents: 1,
    applicationTrend: [18, 9, 22, 31, 14, 26, 24].map((cnt, i) => ({ label: days[i], cnt })),
    applicationStatusDist: [{ status: 'SUBMITTED', cnt: 52 }, { status: 'VIEWED', cnt: 31 }, { status: 'INTERVIEWING', cnt: 24 }, { status: 'OFFER', cnt: 9 }, { status: 'REJECTED', cnt: 28 }]
};
if (EMPTY) {
    hrStats.applicationStatusDist = []; hrStats.applicationTrend = []; hrStats.topJobs = [];
    adminStats.applicationStatusDist = []; adminStats.applicationTrend = [];
}

// ---------------------------------------------------------------- 登录状态
const session = { user: null, token: '' };
export function loginAs(username) {
    session.user = username ? clone(user(username) || users[0]) : null;
    session.token = username ? 'mock-token' : '';
}
export const apiLog = [];
function log(method, url, ok, ms, note) {
    apiLog.push({ method, url, ok, ms, note });
    window.dispatchEvent(new CustomEvent('api-log', { detail: apiLog[apiLog.length - 1] }));
}

// ---------------------------------------------------------------- 路由
const routes = [];
function route(method, pattern, handler) {
    const keys = [];
    const re = new RegExp('^' + pattern.replace(/:(\w+)/g, (_, key) => { keys.push(key); return '([^/]+)'; }) + '$');
    routes.push({ method, re, keys, handler });
}
async function dispatch(method, url, data) {
    const started = Date.now();
    await sleep(DELAY);
    const path = String(url).split('?')[0];
    for (const r of routes) {
        if (r.method !== method) continue;
        const match = path.match(r.re);
        if (!match) continue;
        const params = {};
        r.keys.forEach((key, i) => { params[key] = match[i + 1]; });
        try {
            const result = await r.handler(params, data || {});
            log(method, url, true, Date.now() - started);
            return clone(result);
        } catch (e) {
            log(method, url, false, Date.now() - started, e.message);
            throw e;
        }
    }
    log(method, url, false, 0, '没有对应的假接口');
    throw new Error('预览里没有这个接口：' + method + ' ' + url);
}
export const get = (url, data) => dispatch('GET', url, data);
export const post = (url, data) => dispatch('POST', url, data);
export const put = (url, data) => dispatch('PUT', url, data);
export const del = (url) => dispatch('DELETE', url, {});
export const uploadResume = () => dispatch('POST', '/biz/resumes/upload', {});

export function getUser() { return clone(session.user); }
export function getToken() { return session.token; }
export function setAuth(data) { session.token = data.token; session.user = clone(data.user); }
export function clearAuth() { session.token = ''; session.user = null; }
export function homeByRole(role) {
    if (role === 'HR') return '/pages/hr/home';
    if (role === 'ADMIN') return '/pages/admin/home';
    return '/pages/seeker/home';
}
export function requireLogin(role) {
    if (!session.user || !session.token) return null;
    if (role && session.user.role !== role) return null;
    return clone(session.user);
}
export function doLogout() {
    session.token = '';
    session.user = null;
    uni.reLaunch({ url: '/pages/login/login' });
}

// error 场景：这些是会调用智能体的接口
const AI_PATHS = /\/ai$|\/recommend$|\/match$|\/generate$|\/chat\/(send|start)$/;
const aiFailed = (url) => scenario === 'error' && AI_PATHS.test(String(url));
const aiFail = (url) => { if (aiFailed(url)) fail('大模型调用失败，请稍后重试'); };

// ---------------------------------------------------------------- 求职者
// 投递人数：列表和详情接口都会带，卡片上显示用（写死的演示数字，和下面的投递记录条数无关）
const appCount = (id) => 20 + (Number(id) * 7) % 60;
const recentCount = (id) => (Number(id) * 3) % 9;
route('GET', '/biz/jobs/list', (p, q) => {
    const keyword = String(q.keyword || '').trim();
    // 和真实接口一致：关键词匹配岗位名称 / 技能 / 企业，城市、类别精确匹配
    const city = String(q.city || '').trim();
    const category = String(q.category || '').trim();
    const hit = (job) => (!keyword || [job.title, job.skills, job.companyName].join(' ').includes(keyword))
        && (!city || job.city === city) && (!category || job.category === category);
    return list(EMPTY ? [] : allJobs.filter((job) => job.status === 'PUBLISHED').filter(hit).map((job) => ({
        ...decorateJob(job), applicationCount: appCount(job.id), recentApplicationCount: recentCount(job.id)
    })), q.page, q.size);
});
route('GET', '/biz/jobs/recommend', async (p, q) => {
    aiFail('/biz/jobs/recommend');
    await sleep(600);
    const pool = allJobs.filter((job) => job.status === 'PUBLISHED');
    const reasonModel = ['技能重合：Java、Spring Boot、MySQL、Redis 都出现在岗位要求里', '有同类招聘系统的项目经历，岗位方向一致', '熟悉 Spring Cloud 与微服务，和岗位职责对口', 'MySQL、Redis 满足岗位的数据存储要求', '有 Vue 基础，可以配合全栈工作'];
    const reasonRule = '技能与岗位要求重合度高，方向一致，有相关项目经历。';
    return {
        items: EMPTY ? [] : pool.slice(0, 6).map((job, i) => ({
            jobId: job.id, title: job.title, city: job.city, jobType: job.jobType, salaryMin: job.salaryMin, salaryMax: job.salaryMax,
            skills: job.skills, score: [92, 88, 84, 79, 73, 66][i], reason: scenario === 'rule' ? reasonRule : reasonModel[i % reasonModel.length]
        })),
        aiMeta: aiMeta(),
        recall: scenario === 'rule' ? { directions: [], total: pool.length, recalled: 10, method: 'rule' } : { directions: ['后端开发', '全栈开发'], total: pool.length, recalled: 10, method: 'vector' }
    };
});
route('GET', '/biz/jobs/detail/:id', (p) => {
    if (EMPTY) fail('岗位不存在');
    const job = decorateJob(findJob(p.id));
    // 详情里带发布这个岗位的 HR 和投递人数
    return { ...job, applied: job.id === 1, hrName: '张招聘', applicationCount: appCount(job.id), recentApplicationCount: recentCount(job.id) };
});
// 相似岗位：同类别、技能重合的其它在招岗位，最多 5 个
route('GET', '/biz/jobs/:id/similar', (p) => {
    if (EMPTY) return [];
    const job = findJob(p.id);
    const share = (other) => String(job.skills || '').split(',').filter((s) => String(other.skills || '').includes(s.trim())).length;
    return allJobs
        .filter((x) => x.id !== job.id && x.status === 'PUBLISHED' && x.category === job.category)
        .sort((a, b) => (b.city === job.city) - (a.city === job.city) || share(b) - share(a))
        .slice(0, 5)
        .map((x) => ({ id: x.id, title: x.title, companyName: x.companyName, city: x.city, salaryMin: x.salaryMin, salaryMax: x.salaryMax, jobType: x.jobType, educationReq: x.educationReq, experienceReq: x.experienceReq, category: x.category, skills: x.skills, applicationCount: appCount(x.id), recentApplicationCount: recentCount(x.id) }));
});
route('GET', '/biz/jobs/:id/match', async (p, q) => {
    aiFail('/match');
    await sleep(900);
    const model = {
        score: 86,
        summary: '简历里的 Java、Spring Boot、MySQL、Redis 与岗位要求高度重合，有招聘系统项目经历；缺少 Spring Cloud 的实际落地经验，也没有高可用保障的经历。',
        highlights: ['Java / Spring Boot 与岗位要求一致', '有招聘类系统的项目经历', '熟悉 MySQL、Redis'],
        gaps: ['Spring Cloud 微服务经验不足', '没有系统高可用方面的经验']
    };
    const rule = { score: 81, summary: '技能与岗位要求重合度高，方向一致，有相关项目经历。', highlights: ['技能重合：Java、Spring Boot、MySQL、Redis'], gaps: ['缺少微服务相关技能'] };
    return { ...(scenario === 'rule' ? rule : model), aiMeta: aiMeta() };
});
route('GET', '/biz/resumes/my', () => (EMPTY ? [] : resumes));
route('GET', '/biz/resumes/detail/:id', (p) => {
    const r = resumes.find((x) => x.id === Number(p.id));
    if (!r) fail('简历不存在');
    return r;
});
route('PUT', '/biz/resumes/:id/default', (p) => { resumes.forEach((r) => { r.isDefault = r.id === Number(p.id) ? 1 : 0; }); return null; });
route('POST', '/biz/resumes/:id/reparse', (p) => {
    const r = resumes.find((x) => x.id === Number(p.id));
    if (r) { r.status = 'PARSED'; r.parseSource = src(); }
    return r;
});
route('DELETE', '/biz/resumes/:id', (p) => {
    const i = resumes.findIndex((x) => x.id === Number(p.id));
    if (i >= 0) resumes.splice(i, 1);
    return null;
});
route('GET', '/biz/applications/my', () => (EMPTY ? [] : seekerApps));
route('POST', '/biz/applications/apply', (p, body) => {
    seekerApps.unshift({ id: 510, jobId: body.jobId, jobTitle: findJob(body.jobId).title, companyName: findJob(body.jobId).companyName, jobCity: findJob(body.jobId).city, salaryMin: findJob(body.jobId).salaryMin, salaryMax: findJob(body.jobId).salaryMax, status: 'SUBMITTED', matchScore: null, matchSource: null, coverLetter: body.coverLetter || '', createdAt: iso(new Date()) });
    const job = allJobs.find((x) => x.id === body.jobId);
    if (job) job.applied = true;
    return null;
});
route('PUT', '/biz/applications/:id/withdraw', (p) => {
    const a = seekerApps.find((x) => x.id === Number(p.id));
    if (a) a.status = 'WITHDRAWN';
    return null;
});
route('GET', '/biz/applications/:id/agents', async () => {
    await sleep(200);
    if (aiFailed('/agents')) fail('智能体调用记录暂不可用');
    return traceOf();
});
route('GET', '/biz/interviews/chat/summary', () => (EMPTY ? [] : Object.values(chats).map((c) => ({ applicationId: c.applicationId, status: c.status, source: c.source, sessionNo: c.sessionNo, current: c.current, questionCount: c.questionCount, turns: c.turns }))));
route('GET', '/biz/interviews/chat/records', (p, q) => {
    const chat = chats[q.applicationId] || (EMPTY ? null : buildChat(q.applicationId));
    return withStatus(chat) || { applicationId: Number(q.applicationId), status: 'NONE', source: null, messages: [], applicationStatus: appStatus(q.applicationId) };
});
// 页面每隔一会儿问一次：面试官已经说出来了多少
route('GET', '/biz/interviews/chat/streaming', (p, q) => ({ ...(streams[q.applicationId] || { phase: 'none', partial: '' }) }));
// 完成面试：面试没结束先结束，投递进入「面试中」
route('POST', '/biz/interviews/chat/complete', (p, body) => {
    const chat = chats[body.applicationId];
    let changed = false;
    if (chat) {
        if (chat.status === 'ACTIVE') {
            chat.status = 'FINISHED';
            chat.messages.push({ id: chat.messages.reduce((m, x) => Math.max(m, x.id), 0) + 1, role: 'SYSTEM', action: 'finish', questionNo: chat.current, content: '面试已结束', source: null, createdAt: iso(new Date()) });
        }
        const app = seekerApps.find((a) => a.id === Number(body.applicationId));
        if (app && app.status !== 'INTERVIEWING') {
            app.status = 'INTERVIEWING';
            changed = true;
        }
    }
    return { ...withStatus(chat), changed };
});
route('POST', '/biz/interviews/chat/start', async (p, body) => {
    aiFail('/chat/start');
    await sleep(800);
    const chat = buildChat(body.applicationId);
    chat.messages = chat.messages.slice(0, 2);
    chat.current = 1; chat.probes = 0; chat.turns = 1;
    chats[body.applicationId] = chat;
    return chat;
});
route('POST', '/biz/interviews/chat/send', async (p, body) => {
    aiFail('/chat/send');
    const key = body.applicationId;
    const chat = chats[key] || buildChat(key);
    const nextId = chat.messages.reduce((m, x) => Math.max(m, x.id), 0) + 1;
    chat.messages.push({ id: nextId, role: 'CANDIDATE', action: 'answer', questionNo: chat.current, content: body.content, source: null, createdAt: iso(new Date()) });
    chat.turns += 1;
    const last = chat.messages[chat.messages.length - 2];
    let reply;
    if (last.role === 'INTERVIEWER' && last.action === 'ask') {
        chat.probes += 1;
        reply = { role: 'INTERVIEWER', action: 'probe', questionNo: chat.current, content: '能再具体一点吗？比如说说当时为什么要这样做，有没有对比过别的方案？', source: src() };
    } else if (chat.current >= chat.questionCount) {
        chat.status = 'FINISHED';
        reply = { role: 'INTERVIEWER', action: 'wrap_up', questionNo: null, content: '好的，今天的面试就到这里，感谢你的时间。后续结果会由 HR 与你联系。', source: src() };
    } else {
        chat.current += 1;
        reply = { role: 'INTERVIEWER', action: 'ask', questionNo: chat.current, content: `第 ${chat.current} 题：` + modelQuestions[(chat.current - 1) % modelQuestions.length].content, source: src() };
    }
    // 大模型主持时是流式的：先想一会儿，再一段一段往外说，这期间 streaming 接口能取到已经说出来的部分
    streams[key] = { phase: 'thinking', partial: '' };
    if (scenario === 'rule' || scenario === 'old') {
        await sleep(400);
    } else {
        await sleep(600);
        for (let i = 4; i < reply.content.length; i += 5) {
            streams[key] = { phase: 'speaking', partial: reply.content.slice(0, i) };
            await sleep(35);
        }
    }
    chat.messages.push({ id: nextId + 1, ...reply, createdAt: iso(new Date()) });
    chat.turns += 1;
    streams[key] = { phase: 'done', partial: '' };
    return withStatus(chat);
});
route('POST', '/biz/interviews/chat/finish', (p, body) => withStatus(chats[body.applicationId]));
route('GET', '/biz/interviews/my', () => (EMPTY ? [] : seekerInterviews));
route('PUT', '/biz/interviews/:id/status', (p, body) => {
    [seekerInterviews, hrInterviews].forEach((items) => items.forEach((i) => { if (i.id === Number(p.id)) i.status = body.status; }));
    return null;
});
route('GET', '/user/auth/info', () => ({ user: clone(session.user), seekerProfile: clone(seeker) }));
route('PUT', '/user/profile/seeker', (p, body) => {
    // 和真实接口一致：手机、邮箱留空表示不修改
    ['realName', 'gender', 'city', 'education', 'school', 'major', 'workYears', 'skills', 'selfIntro'].forEach((k) => {
        if (body[k] !== undefined) seeker[k] = body[k];
    });
    if (session.user && body.phone) session.user.phone = body.phone;
    if (session.user && body.email) session.user.email = body.email;
    return null;
});
// 用简历解析结果补全档案里还空着的项；已经填过的不动。filled 里是补上的项的名字，和真实接口一致
route('POST', '/user/profile/seeker/fill', (p, body) => {
    const map = { name: ['realName', '姓名'], city: ['city', '城市'], education: ['education', '学历'], school: ['school', '学校'], major: ['major', '专业'], workYears: ['workYears', '工作年限'], summary: ['selfIntro', '自我介绍'] };
    const filled = [];
    Object.entries(map).forEach(([from, [to, label]]) => {
        if (body[from] != null && body[from] !== '' && (seeker[to] == null || seeker[to] === '' || seeker[to] === 0)) {
            seeker[to] = body[from];
            filled.push(label);
        }
    });
    if (!seeker.skills && Array.isArray(body.skills) && body.skills.length) {
        seeker.skills = body.skills.join(', ');
        filled.push('技能');
    }
    return { filled, profile: clone(seeker) };
});
route('PUT', '/user/profile/password', () => null);

// ---------------------------------------------------------------- HR
route('GET', '/biz/stats/hr/overview', () => hrStats);
route('GET', '/biz/stats/admin/overview', () => adminStats);
route('GET', '/user/profile/company', () => clone(companies[0]));
route('PUT', '/user/profile/company', (p, body) => { Object.assign(companies[0], body); return null; });
route('GET', '/biz/jobs/categories', () => ['后端开发', '前端开发', '算法', '测试', '移动端', '全栈开发', '技术管理', '网络工程', '网络安全', '区块链', '嵌入式', '产品运营', '数据分析']);
route('GET', '/biz/jobs/my', (p, q) => {
    const mine = allJobs.filter((job) => job.companyId === 1);
    const hit = q.status ? mine.filter((job) => job.status === q.status) : mine;
    return list(EMPTY ? [] : hit, q.page, q.size);
});
route('POST', '/biz/jobs/detail/ai', async (p, body) => {
    aiFail('/biz/jobs/detail/ai');
    await sleep(1200);
    if (scenario === 'rule') {
        return { highlights: [], keywords: [], lookingFor: null, responsibilities: String(body.description || '').split(/[;；\n]/).map((s) => s.trim()).filter(Boolean), aiMeta: aiMeta() };
    }
    return {
        highlights: ['招聘 SaaS 平台核心模块的开发机会', '参与微服务架构从 0 到 1 的搭建', '和算法团队一起落地智能匹配', '规范的研发流程与代码评审'],
        keywords: ['Java', 'Spring Boot', 'Spring Cloud', 'MySQL', 'Redis', '微服务'],
        lookingFor: '有 1-3 年 Java 后端经验、写过完整业务模块、愿意深入理解业务的工程师。',
        responsibilities: ['负责招聘 SaaS 平台后端服务的设计与开发', '参与微服务架构搭建与优化', '负责核心业务模块的接口设计', '保障系统的高可用与高性能'],
        aiMeta: aiMeta()
    };
});
route('POST', '/biz/jobs', (p, body) => { allJobs.push({ ...body, id: 950, companyId: 1, hrUserId: 2, viewCount: 0, createdAt: iso(new Date()), companyName: '星辰科技有限公司' }); return null; });
route('PUT', '/biz/jobs/:id', (p, body) => { const job = allJobs.find((x) => x.id === Number(p.id)); if (job) Object.assign(job, body); return null; });
route('PUT', '/biz/jobs/:id/status', (p, body) => {
    allJobs.forEach((job) => { if (job.id === Number(p.id)) job.status = body.status; });
    return null;
});
route('GET', '/biz/applications/hr/list', (p, q) => {
    const hit = q.status ? candidates.filter((c) => c.status === q.status) : candidates;
    return list(EMPTY ? [] : hit, q.page, q.size);
});
const findCandidate = (id) => candidates.find((c) => c.id === Number(id)) || candidates[0];
route('GET', '/biz/applications/detail/:id', (p) => findCandidate(p.id));
route('PUT', '/biz/applications/:id/status', (p, body) => {
    const c = findCandidate(p.id);
    c.status = body.status;
    const a = seekerApps.find((x) => x.id === c.id - 100);
    if (a) a.status = body.status;
    return null;
});
route('POST', '/biz/talents/add', (p, body) => {
    const c = findCandidate(body.seekerId ? candidates.find((x) => x.seekerId === body.seekerId)?.id : undefined);
    talents.unshift({ id: Date.now(), realName: c.realName, seekerName: c.seekerName, education: c.education, school: c.school, city: c.seekerCity, workYears: c.workYears, seekerPhone: c.seekerPhone, seekerEmail: c.seekerEmail, seekerSkills: c.seekerSkills, tags: body.tags || '', note: body.note || '', createdAt: iso(new Date()) });
    return null;
});
route('GET', '/biz/talents/list', (p, q) => {
    const keyword = String(q.keyword || '').trim();
    const hit = talents.filter((t) => !keyword || [t.realName, t.seekerSkills, t.tags, t.note].join(' ').includes(keyword));
    return list(EMPTY ? [] : hit, q.page, q.size);
});
route('PUT', '/biz/talents/:id', (p, body) => {
    const t = talents.find((x) => x.id === Number(p.id));
    if (t) { t.tags = body.tags; t.note = body.note; }
    return null;
});
route('DELETE', '/biz/talents/:id', (p) => {
    const i = talents.findIndex((x) => x.id === Number(p.id));
    if (i >= 0) talents.splice(i, 1);
    return null;
});
route('GET', '/biz/interviews/hr', () => (EMPTY ? [] : hrInterviews));
route('GET', '/biz/interviews/detail/:id', (p) => hrInterviews.find((x) => x.id === Number(p.id)) || hrInterviews[0]);
route('POST', '/biz/interviews', (p, body) => {
    hrInterviews.unshift({ id: 750, applicationId: body.applicationId, jobId: 601, realName: seeker.realName, seekerName: seeker.realName, jobTitle: findJob(1).title, companyName: '星辰科技有限公司', status: 'SCHEDULED', interviewTime: body.interviewTime, type: body.type, location: body.location, remark: body.remark, seekerPhone: '13812345678', education: '本科', school: '浙江大学' });
    return null;
});
route('GET', '/biz/questions/list', (p, q) => (EMPTY ? [] : questionsFor(q.applicationId)));
route('POST', '/biz/questions/generate', async (p, body) => {
    aiFail('/biz/questions/generate');
    await sleep(1800);
    return questionsFor(body.applicationId);
});
route('GET', '/biz/interviews/chat/transcript', (p, q) => {
    const chat = chats[q.applicationId] || (EMPTY ? null : buildChat(q.applicationId));
    if (!chat) return { status: 'NONE', source: null, sessionNo: 0, current: 0, questionCount: 0, turns: 0, text: '' };
    const text = chat.messages.filter((m) => m.role !== 'SYSTEM').map((m) => (m.role === 'INTERVIEWER' ? '问：' : '答：') + m.content).join('\n');
    return { status: chat.status, source: chat.source, sessionNo: chat.sessionNo, current: chat.current, questionCount: chat.questionCount, turns: chat.turns, text };
});
route('GET', '/biz/evaluations/by-interview/:id', (p) => clone(evaluations[p.id] || null));
route('POST', '/biz/evaluations/generate', async (p, body) => {
    aiFail('/biz/evaluations/generate');
    await sleep(2200);
    const result = scenario === 'rule' || scenario === 'old' ? ruleEvaluation : modelEvaluation;
    evaluations[body.interviewId] = result;
    return result;
});

// ---------------------------------------------------------------- 管理员
route('GET', '/user/admin/users', (p, q) => {
    const keyword = String(q.keyword || '').trim();
    const hit = adminUsers.filter((u) => (!q.role || u.role === q.role) && (!keyword || [u.username, u.nickname, u.phone].join(' ').includes(keyword)));
    return list(EMPTY ? [] : hit, q.page, q.size);
});
route('PUT', '/user/admin/users/:id/status', (p, body) => { adminUsers.forEach((u) => { if (u.id === Number(p.id)) u.status = body.status; }); return null; });
route('GET', '/biz/admin/jobs', (p, q) => {
    const keyword = String(q.keyword || '').trim();
    const hit = adminJobs.filter((job) => (!q.status || job.status === q.status) && (!keyword || [job.title, job.companyName].join(' ').includes(keyword)));
    return list(EMPTY ? [] : hit, q.page, q.size);
});
route('PUT', '/biz/admin/jobs/:id/status', (p, body) => { adminJobs.forEach((job) => { if (job.id === Number(p.id)) job.status = body.status; }); return null; });
route('GET', '/biz/admin/companies', (p, q) => {
    const keyword = String(q.keyword || '').trim();
    return list(EMPTY ? [] : adminCompanies.filter((c) => !keyword || c.name.includes(keyword)), q.page, q.size);
});
// 管理员首页三张卡片点进去的只读列表
const adminApplications = seekerApps.concat(candidates.map((c) => ({ id: c.id + 1000, jobId: c.jobId, jobTitle: c.jobTitle, jobCity: c.seekerCity, companyName: '星辰科技有限公司', status: c.status, seekerName: c.seekerName, realName: c.realName, matchScore: c.matchScore, createdAt: c.createdAt })))
    .map((a) => ({ ...a, seekerId: 1 }));
route('GET', '/biz/admin/applications', (p, q) => {
    const keyword = String(q.keyword || '').trim();
    const hit = adminApplications.filter((a) => (!q.status || a.status === q.status) && (!keyword || [a.jobTitle, a.companyName, a.seekerName, a.realName].join(' ').includes(keyword)));
    return list(EMPTY ? [] : hit, q.page, q.size);
});
const adminInterviews = seekerInterviews.map((i) => ({ ...i }));
route('GET', '/biz/admin/interviews', (p, q) => {
    const keyword = String(q.keyword || '').trim();
    const hit = adminInterviews.filter((i) => (!q.status || i.status === q.status) && (!keyword || [i.jobTitle, i.companyName, i.seekerName, i.realName, i.hrName].join(' ').includes(keyword)));
    return list(EMPTY ? [] : hit, q.page, q.size);
});
const adminTalents = talents.map((t) => ({ ...t, hrName: '张招聘', companyName: '星辰科技有限公司' }));
route('GET', '/biz/admin/talents', (p, q) => {
    const keyword = String(q.keyword || '').trim();
    const hit = adminTalents.filter((t) => !keyword || [t.seekerName, t.realName, t.seekerSkills, t.tags, t.hrName].join(' ').includes(keyword));
    return list(EMPTY ? [] : hit, q.page, q.size);
});

// ---------------------------------------------------------------- 消息 / 登录
const notices = () => (session.user && session.user.role === 'HR' ? hrNotices : session.user && session.user.role === 'SEEKER' ? seekerNotices : hrNotices);
route('GET', '/biz/notifications/list', (p, q) => list(EMPTY ? [] : notices(), q.page, q.size));
route('GET', '/biz/notifications/unread-count', () => ({ count: notices().filter((n) => n.isRead === 0).length }));
route('PUT', '/biz/notifications/:id/read', (p) => { notices().forEach((n) => { if (n.id === Number(p.id)) n.isRead = 1; }); return null; });
route('PUT', '/biz/notifications/read-all', () => { notices().forEach((n) => { n.isRead = 1; }); return null; });
route('POST', '/user/auth/login', async (p, body) => {
    await sleep(500);
    const u = user(body.username);
    if (!u || body.password !== (u.username === 'admin' ? 'admin123' : '123456')) fail('用户名或密码错误');
    return { token: 'mock-token', user: clone(u), companyId: u.role === 'HR' ? 1 : undefined };
});
route('POST', '/user/auth/register/seeker', async () => { await sleep(500); return { token: 'mock-token', user: clone(user('seeker01')) }; });
route('POST', '/user/auth/register/hr', async () => { await sleep(500); return { token: 'mock-token', user: clone(user('hr01')), companyId: 1 }; });
