#!/usr/bin/env node
/**
 * 生成演示数据（岗位 / 求职者 / 简历 / 投递 / 面试），输出固定主键的 SQL 脚本。
 *
 * 用法:
 *   node scripts/gen-dataset.mjs                         # 需要大模型的 API Key，输出 sql/expand_dataset.sql
 *   node scripts/gen-dataset.mjs --dry-run --out <文件>   # 不调用大模型，用模板填充，只用于检查脚本本身
 *   node scripts/gen-dataset.mjs --sample --out <文件>    # 只生成一小批并打印样例，正式生成前先看模型写出来的内容
 *
 * 说明:
 * - 岗位按 20 个职位类别（方向）生成，数量呈长尾分布：热门方向几十个，细分方向只有三四个，与真实招聘市场一致
 * - 每个岗位的类别写入 job.category：推荐召回先按它筛（见设计说明 4.9），所以必须填
 * - 大模型只负责写文本（岗位描述、简历等）；主键、归属、投递关系由脚本按固定随机种子决定，可以复现
 * - 主键固定：岗位 100 起，求职者账号 100 起，简历 / 投递 / 面试 100 起。只能在没执行过的库上执行一次
 * - 大模型默认用 DeepSeek，换成任何 OpenAI 兼容的对话接口时改 LLM_BASE_URL / LLM_MODEL
 *   （例如智谱 https://open.bigmodel.cn/api/paas/v4 + glm-5.2）。这几项和 agent-service 读同一份配置：
 *   backend/secrets.env，没有这个文件时才用同名环境变量（未设置 LLM_API_KEY 时沿用 DEEPSEEK_API_KEY）
 * - 脚本不会把 Key 打印出来
 */
import { existsSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadSecrets } from './secrets.mjs';

const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const SECRETS = loadSecrets();
const BASE_URL = SECRETS.LLM_BASE_URL || 'https://api.deepseek.com';
const MODEL = SECRETS.LLM_MODEL || 'deepseek-chat';
const JOB_BATCH = 8;
const SEEKER_BATCH = 3;
const CONCURRENCY = 3;
const SEED = 20261225;
// 演示账号统一使用的密码 123456 的 BCrypt 值，与 sql/data.sql 里的 seeker01、hr01 等账号相同。
// （这个字符串必须和 data.sql 里的逐字一致：之前这里有两个字符写反了，生成出来的 70 个求职者账号一直登不上）
const PASSWORD_HASH = '$2a$10$qMVSDOSq9ZMkpKd/wBdereV/VnR1j9wWw4f0ww2wECE/nkQCLwANa';

const CITIES = ['北京', '上海', '深圳', '杭州', '广州', '成都', '南京', '武汉'];
const EDUCATIONS = ['大专', '本科', '硕士', '博士'];
const EDUCATION_REQS = ['不限', '大专', '本科', '硕士', '博士'];
const EXPERIENCE_REQS = ['应届', '1-3年', '3-5年', '5年以上', '不限'];
const JOB_TYPES = ['全职', '实习', '兼职'];
// 现有 6 家企业及其 HR 账号（company.id, sys_user.id）
const COMPANIES = [[1, 2], [2, 3], [3, 6], [4, 7], [5, 8], [6, 9]];

// 20 个职位类别：名称、方向说明、生成的岗位数与求职者数、兜底技能
const CATEGORIES = [
  { name: '后端开发', blurb: '服务端接口与业务系统开发，Java / Go / Python 为主', jobs: 55, seekers: 7, skills: 'Java,Spring Boot,MySQL,Redis,微服务' },
  { name: '前端开发', blurb: 'Web 前端页面、组件与工程化', jobs: 42, seekers: 6, skills: 'Vue,React,TypeScript,JavaScript,CSS' },
  { name: '算法', blurb: '机器学习、深度学习、NLP / CV / 推荐系统', jobs: 36, seekers: 6, skills: 'Python,PyTorch,机器学习,深度学习' },
  { name: '测试', blurb: '功能测试、自动化测试、测试平台开发', jobs: 30, seekers: 5, skills: '测试用例设计,自动化测试,Python,接口测试' },
  { name: '运维/DevOps', blurb: '部署、监控、CI/CD、云平台', jobs: 26, seekers: 4, skills: 'Linux,Docker,Kubernetes,Jenkins,监控' },
  { name: '大数据', blurb: '数据仓库、离线与实时计算', jobs: 22, seekers: 4, skills: 'Hadoop,Spark,Flink,Hive,SQL' },
  { name: '移动端', blurb: 'Android、iOS 与跨平台应用开发', jobs: 20, seekers: 4, skills: 'Android,Kotlin,Swift,Flutter' },
  { name: '嵌入式', blurb: '单片机、驱动、物联网设备开发', jobs: 20, seekers: 4, skills: 'C,C++,STM32,RTOS,ARM' },
  { name: '数据分析', blurb: '业务分析、报表与数据驱动决策', jobs: 18, seekers: 3, skills: 'SQL,Python,Excel,Tableau,统计分析' },
  { name: '网络安全', blurb: '安全攻防、渗透测试、安全运营', jobs: 16, seekers: 3, skills: '渗透测试,Web安全,防火墙,入侵检测' },
  { name: '游戏开发', blurb: '游戏客户端、服务端与引擎', jobs: 14, seekers: 3, skills: 'Unity,UE5,C++,C#' },
  { name: '产品经理', blurb: '需求分析、产品设计、项目推进', jobs: 14, seekers: 3, skills: '需求分析,原型设计,用户研究,项目管理' },
  { name: '基础软件', blurb: '操作系统、编译器、数据库内核', jobs: 9, seekers: 3, skills: 'C,C++,Linux内核,LLVM' },
  { name: 'UI/UX设计', blurb: '界面设计与交互设计', jobs: 8, seekers: 3, skills: 'Figma,交互设计,视觉设计' },
  { name: '技术支持', blurb: '客户问题处理与实施交付', jobs: 7, seekers: 2, skills: '问题排查,客户沟通,SQL,Linux' },
  { name: '全栈开发', blurb: '前后端都负责的多面手，小团队为主', jobs: 6, seekers: 3, skills: 'Vue,Node.js,MySQL,Redis' },
  { name: '数据库/DBA', blurb: '数据库运维、性能优化、备份恢复', jobs: 5, seekers: 2, skills: 'MySQL,Oracle,备份恢复,性能优化' },
  { name: '区块链', blurb: '智能合约与链上应用开发', jobs: 4, seekers: 2, skills: 'Solidity,Go,以太坊,智能合约' },
  { name: '网络工程', blurb: '路由交换、网络规划与运维', jobs: 4, seekers: 2, skills: 'TCP/IP,路由交换,网络规划' },
  { name: '技术管理', blurb: '技术团队与项目管理', jobs: 3, seekers: 1, skills: '团队管理,项目管理,架构设计' },
];

// 求职者跨方向投递时优先考虑的相近方向
const RELATED = {
  '后端开发': ['全栈开发', '运维/DevOps', '基础软件'],
  '前端开发': ['全栈开发', '后端开发', '移动端'],
  '算法': ['数据分析', '大数据'],
  '测试': ['游戏开发', '后端开发', '前端开发'],
  '运维/DevOps': ['数据库/DBA', '网络工程', '后端开发'],
  '大数据': ['数据分析', '后端开发'],
  '移动端': ['前端开发', '全栈开发'],
  '嵌入式': ['基础软件', '移动端'],
  '数据分析': ['大数据', '算法'],
  '网络安全': ['运维/DevOps', '网络工程'],
  '游戏开发': ['前端开发', '后端开发'],
  '产品经理': ['数据分析', 'UI/UX设计'],
  '基础软件': ['嵌入式', '后端开发'],
  'UI/UX设计': ['前端开发', '产品经理'],
  '技术支持': ['运维/DevOps', '网络工程'],
  '全栈开发': ['前端开发', '后端开发'],
  '数据库/DBA': ['运维/DevOps', '大数据'],
  '区块链': ['后端开发', '算法'],
  '网络工程': ['运维/DevOps', '网络安全'],
  '技术管理': ['后端开发', '产品经理'],
};

const APPLICATION_STATUS = [
  ['SUBMITTED', 35], ['VIEWED', 25], ['INTERVIEWING', 15], ['OFFER', 5], ['REJECTED', 15], ['WITHDRAWN', 5],
];

// ---------- 固定种子的随机数，保证主键与关系可复现 ----------
function mulberry32(seed) {
  return () => {
    seed = (seed + 0x6D2B79F5) | 0;
    let t = Math.imul(seed ^ (seed >>> 15), 1 | seed);
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}
const random = mulberry32(SEED);
const randInt = (min, max) => min + Math.floor(random() * (max - min + 1));
const pick = (list) => list[Math.floor(random() * list.length)];
const chance = (p) => random() < p;
const weightedPick = (pairs) => {
  const total = pairs.reduce((sum, [, weight]) => sum + weight, 0);
  let roll = random() * total;
  for (const [value, weight] of pairs) {
    roll -= weight;
    if (roll <= 0) {
      return value;
    }
  }
  return pairs[pairs.length - 1][0];
};

// ---------- 文本与工具 ----------
const clip = (value, max) => (typeof value === 'string' ? value.trim().slice(0, max) : '');
// 压成一行：SQL 与页面展示都更稳定
const oneLine = (value, max) => clip(String(value ?? '').replace(/\s+/g, ' '), max);
const chunk = (items, size) => Array.from({ length: Math.ceil(items.length / size) }, (_, i) => items.slice(i * size, i * size + size));
const groupBy = (items, keyOf) => items.reduce((groups, item) => {
  const key = keyOf(item);
  groups.set(key, [...(groups.get(key) ?? []), item]);
  return groups;
}, new Map());
const pad = (n, width = 3) => String(n).padStart(width, '0');

function sqlStr(value) {
  return `'${String(value ?? '').replaceAll('\\', '\\\\').replaceAll("'", "\\'").replaceAll('\r', '').replaceAll('\n', '\\n')}'`;
}

function datetimeSql(date) {
  const p = (n) => String(n).padStart(2, '0');
  return `${date.getFullYear()}-${p(date.getMonth() + 1)}-${p(date.getDate())} ${p(date.getHours())}:${p(date.getMinutes())}:${p(date.getSeconds())}`;
}

function pastDate(maxDaysAgo, minDaysAgo = 0) {
  return new Date(Date.now() - (minDaysAgo + random() * (maxDaysAgo - minDaysAgo)) * 86400000);
}

// ---------- 调用大模型 ----------
async function chatJson(apiKey, systemPrompt, userPrompt) {
  let lastError;
  for (let attempt = 1; attempt <= 3; attempt++) {
    try {
      const response = await fetch(`${BASE_URL}/chat/completions`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${apiKey}` },
        body: JSON.stringify({
          model: MODEL,
          messages: [
            { role: 'system', content: systemPrompt },
            { role: 'user', content: userPrompt },
          ],
          temperature: 0.9,
          max_tokens: 8192,
          stream: false,
          response_format: { type: 'json_object' },
        }),
        signal: AbortSignal.timeout(180000),
      });
      // 不输出响应体：只报状态码，避免把请求相关信息带进日志
      if (!response.ok) {
        throw new Error(`HTTP ${response.status}`);
      }
      const content = (await response.json()).choices?.[0]?.message?.content ?? '';
      return JSON.parse(content.replace(/^```(?:json)?\s*/i, '').replace(/```\s*$/, ''));
    } catch (error) {
      lastError = error;
      if (attempt < 3) {
        await new Promise((resolveWait) => setTimeout(resolveWait, 5000 * attempt));
      }
    }
  }
  throw new Error(`大模型调用失败（已重试 3 次）: ${lastError?.message ?? lastError}`);
}

async function runPool(tasks, size) {
  let next = 0;
  const worker = async () => {
    while (next < tasks.length) {
      const index = next++;
      await tasks[index](index);
    }
  };
  await Promise.all(Array.from({ length: size }, worker));
}

// ---------- 生成岗位 ----------
const JOB_SYSTEM = '你是招聘网站的内容编辑，熟悉互联网行业各类岗位。只输出 JSON，不要输出任何解释。';

function jobPrompt(category, indexes) {
  return `请生成 ${indexes.length} 个"${category.name}"方向（${category.blurb}）真实感强的招聘岗位，彼此在细分方向、层级、公司类型上有差异，同一批内岗位名称不要重复。

每个岗位包含以下字段：
- title：岗位名称，8~20 个字，不带序号
- city：从 ${CITIES.join('、')} 中选一个
- salaryMin、salaryMax：薪资下限和上限，整数，单位 K/月，与岗位层级匹配，下限小于上限
- jobType："全职"、"实习"、"兼职" 三选一，以全职为主
- educationReq："不限"、"大专"、"本科"、"硕士"、"博士" 五选一
- experienceReq："应届"、"1-3年"、"3-5年"、"5年以上"、"不限" 五选一
- skills：5~7 个技能标签，用英文逗号分隔，总长不超过 60 字
- responsibilities：岗位职责，3~5 条，字符串数组，每条 12~30 个字，以动词开头，不带序号和句号
- requirements：任职要求，3~5 条，字符串数组，每条 12~30 个字，分别涉及专业背景、技能和经验，不带序号和句号

只输出这样的 JSON：{"jobs": [ {...}, ... ]}`;
}

function fallbackJob(category, index) {
  const level = ['工程师', '开发工程师', '高级工程师', '助理工程师', '专员'][index % 5];
  const salary = [[8, 15], [12, 20], [18, 30], [6, 10], [10, 18]][index % 5];
  return {
    title: `${category.name}${level}`,
    city: CITIES[index % CITIES.length],
    salaryMin: salary[0],
    salaryMax: salary[1],
    jobType: '全职',
    educationReq: '本科',
    experienceReq: EXPERIENCE_REQS[index % EXPERIENCE_REQS.length],
    skills: category.skills,
    description: `负责${category.name}方向（${category.blurb}）的日常工作，参与需求评审与方案设计，按计划完成开发或交付任务，配合团队解决线上问题，并持续优化产品质量与效率。`,
    requirements: `${category.blurb}方向的相关专业背景，熟悉${category.skills.split(',').slice(0, 3).join('、')}，具备良好的沟通能力和责任心，能独立分析和解决问题，有相关项目经验者优先。`,
  };
}

function normalizeJob(raw, category, index) {
  const fallback = fallbackJob(category, index);
  let salaryMin = Number.parseInt(raw?.salaryMin, 10);
  let salaryMax = Number.parseInt(raw?.salaryMax, 10);
  if (!(salaryMin > 0) || !(salaryMax >= salaryMin)) {
    [salaryMin, salaryMax] = [fallback.salaryMin, fallback.salaryMax];
  }
  // 模型写成短条目，这里拼成分号连接的一段话，与已有岗位的写法一致
  const responsibilities = sentences(raw?.responsibilities);
  const requirementItems = sentences(raw?.requirements);
  return {
    repaired: !clip(raw?.title, 1) || !clip(raw?.skills, 1) || responsibilities.length < 2 || requirementItems.length < 2,
    title: clip(raw?.title, 60) || fallback.title,
    city: CITIES.includes(raw?.city) ? raw.city : fallback.city,
    salaryMin,
    salaryMax,
    jobType: JOB_TYPES.includes(raw?.jobType) ? raw.jobType : '全职',
    educationReq: EDUCATION_REQS.includes(raw?.educationReq) ? raw.educationReq : '不限',
    experienceReq: EXPERIENCE_REQS.includes(raw?.experienceReq) ? raw.experienceReq : '不限',
    skills: oneLine(raw?.skills, 120).replaceAll('，', ',') || fallback.skills,
    description: responsibilities.length >= 2 ? responsibilities.join('；') + '。' : fallback.description,
    requirements: requirementItems.length >= 2 ? requirementItems.join('；') + '。' : fallback.requirements,
  };
}

/** 把模型返回的条目清洗成干净的短句：去掉首尾序号和句号，只保留有实际内容的 */
function sentences(value) {
  return (Array.isArray(value) ? value : [])
    .map((item) => oneLine(typeof item === 'string' ? item : item?.text, 80)
      .replace(/^\s*(?:\d+|[（(]\d+[)）])[.、．)）]\s*/, '')
      .replace(/[。．.]\s*$/, ''))
    .filter((item) => item.length >= 8)
    .slice(0, 6);
}

// ---------- 生成求职者 ----------
const SEEKER_SYSTEM = '你是招聘网站的内容编辑，熟悉高校专业与互联网行业的职业路径。只输出 JSON，不要输出任何解释。';

// 库里已经在用的名字（演示 HR、管理员、手工建的求职者）和占位名：生成的求职者不能和它们重名
const RESERVED_NAMES = ['系统管理员', '张招聘', '李敏', '孙丽', '周杰', '吴静', '郑凯', '王小明', '陈思思',
  '张三', '李四', '王五', '赵六', '钱七', '孙八', '周九', '吴十'];
// 模型没给名字、或者给出的名字和别人重复时，从这里按“姓 + 名”取一个还没用过的
const SURNAMES = ['周', '林', '郑', '徐', '高', '梁', '宋', '唐', '冯', '董', '袁', '崔', '卢', '程', '魏', '蒋', '段', '潘', '杜', '温',
  '康', '尹', '傅', '齐', '钟', '汪', '金', '廖', '鲁', '常', '展', '荣', '喻', '岳', '游', '苏', '沈', '罗', '陈', '何', '谢',
  '姚', '龚', '吕', '白', '顾', '柳', '童', '闵', '岑', '甄', '骆', '邓', '韩', '秦', '乔', '江', '邹', '石', '郝', '曹', '侯',
  '范', '方', '彭', '严', '叶', '江', '夏', '钟', '邵', '万'];
const GIVEN_MALE = ['泽宇', '嘉树', '皓轩', '铭泽', '俊驰', '鸿飞', '启铭', '奕辰', '睿哲', '明远', '冠廷', '子昂', '牧之', '立诚',
  '正昊', '立言', '文博', '泓毅', '浩淼', '嘉铭', '天佑', '骏韬', '永康', '英杰', '竣凯', '浩宇', '振宇', '卓然', '晟睿', '子墨',
  '志远', '博文', '泽楷', '一凡', '晨曦', '鹏飞', '景行', '思远'];
const GIVEN_FEMALE = ['雨桐', '诗涵', '晓萱', '静姝', '梦洁', '雅雯', '若曦', '语嫣', '清妍', '婉清', '梓琳', '嘉怡', '悦宁',
  '依依', '瑾瑜', '雨萱', '思颖', '佳宁', '欣怡', '若楠', '静雯', '芷晴', '可欣', '晓彤', '心悦', '慧敏', '舒扬'];
const usedNames = new Set(RESERVED_NAMES);
let fallbackNo = 0;

/** 求职者的名字：用模型给的那一个；没有、不合格式、是占位名或者和前面的重名时，按性别另取一个没用过的 */
function uniqueName(raw, gender) {
  if (/^[\u4e00-\u9fa5]{2,4}$/.test(raw ?? '') && !usedNames.has(raw)) {
    usedNames.add(raw);
    return raw;
  }
  const given = gender === '女' ? GIVEN_FEMALE : GIVEN_MALE;
  for (;;) {
    const name = SURNAMES[fallbackNo % SURNAMES.length] + given[Math.floor(fallbackNo / SURNAMES.length) % given.length];
    fallbackNo++;
    if (!usedNames.has(name)) {
      usedNames.add(name);
      return name;
    }
  }
}

function seekerPrompt(category, indexes) {
  const levels = indexes.map((i) => EXPERIENCE_REQS[i % 4]).join('、');
  return `请生成 ${indexes.length} 位求职"${category.name}"方向（${category.blurb}）的求职者，工作年限分别为 ${levels}，彼此在学校层次、专业、细分方向上有差异。

每位求职者包含以下字段：
- realName：中文姓名，以三个字的为主（十个人里七八个），其余两个字的；同一个人群里不要重名，也不要用“张三”“李四”“王五”这类占位名
- gender："男" 或 "女"
- birthDate：出生日期，格式 YYYY-MM-DD，年龄在 22~35 岁之间，与工作年限大致匹配
- education："大专"、"本科"、"硕士"、"博士" 四选一
- school：真实存在的高校名称，层次与学历大致匹配
- major：专业名称
- workYears：工作年限，0~12 的整数
- city：从 ${CITIES.join('、')} 中选一个
- skills：4~8 个技能标签，用英文逗号分隔，总长不超过 80 字
- selfIntro：自我评价，2~3 句话，字符串数组，每句 15~30 个字
- workExperiences：工作或实习经历，与工作年限匹配（workYears 为 0 时只写实习；工作过 3 年以内的写 1 段，更久的写 2 段），数组，每项是对象 {period（如 "2022.07-2024.03"，工作时间应在毕业年份前后）, company（公司或单位名称）, title（职位）, duties（工作内容，两三句话，40~80 个字）}
- projects：项目经历，1~3 个，数组，每项是对象 {name（项目名称）, role（担任角色）, description（项目内容与本人贡献，50~100 个字）}

只输出这样的 JSON：{"seekers": [ {...}, ... ]}`;
}

/** 教育起止年份：按学制往前推，毕业时间按工作年限往前推 */
function educationPeriod(seeker) {
  const years = { 大专: 3, 本科: 4, 硕士: 3, 博士: 4 }[seeker.education] ?? 4;
  const end = new Date().getFullYear() - seeker.workYears;
  return years + ' 年制，' + (end - years) + '-' + end + ' 毕业';
}

/** 工作或实习经历条目；缺少职位或工作内容的条目丢弃 */
function experiences(value) {
  return (Array.isArray(value) ? value : [])
    .map((item) => ({
      period: oneLine(item?.period, 20),
      company: oneLine(item?.company, 40),
      title: oneLine(item?.title, 40),
      duties: oneLine(item?.duties, 150),
    }))
    .filter((item) => item.title && item.duties.length >= 10)
    .slice(0, 3);
}

function projects(value) {
  return (Array.isArray(value) ? value : [])
    .map((item) => ({
      name: oneLine(item?.name, 40),
      role: oneLine(item?.role, 20),
      description: oneLine(item?.description, 200),
    }))
    .filter((item) => item.name && item.description.length >= 15)
    .slice(0, 3);
}

/**
 * 用结构化字段拼出完整简历。首行固定为"求职意向：<类别名>"：评估召回效果时按这一行识别求职方向。
 * 模型没给经历或项目时用通用描述补上，保证小节齐全。
 */
function composeResumeText(category, seeker) {
  const lines = ['求职意向：' + category.name, '', '教育背景', educationPeriod(seeker) + ' ' + seeker.school + ' ' + seeker.major + ' ' + seeker.education];
  const employed = seeker.workYears > 0 || seeker.workExperiences.length > 0;
  lines.push('', employed ? '工作经历' : '实习经历');
  if (seeker.workExperiences.length) {
    for (const experience of seeker.workExperiences) {
      lines.push([experience.period, experience.company, experience.title].filter(Boolean).join(' '), experience.duties);
    }
  } else if (employed) {
    lines.push('近 ' + seeker.workYears + ' 年从事' + category.name + '相关工作，参与过多个相关项目。');
  } else {
    lines.push('在校期间完成过两段与' + category.name + '相关的实习，参与了' + category.name + '方向的实际工作。');
  }
  lines.push('', '项目经历');
  if (seeker.projects.length) {
    for (const project of seeker.projects) {
      lines.push(project.name + (project.role ? '（' + project.role + '）' : ''), project.description);
    }
  } else {
    lines.push('参与' + category.name + '相关的课程或团队项目，负责其中一部分设计与实现。');
  }
  lines.push('', '专业技能', seeker.skills.split(',').map((skill) => skill.trim()).filter(Boolean).join('、'));
  lines.push('', '自我评价', seeker.selfIntro);
  return lines.join('\n');
}

function normalizeSeeker(raw, category, index) {
  const education = EDUCATIONS.includes(raw?.education) ? raw.education : '本科';
  const workYears = Number.isInteger(raw?.workYears) && raw.workYears >= 0 && raw.workYears <= 12
    ? raw.workYears : EXPERIENCE_REQS.indexOf(EXPERIENCE_REQS[index % 4]);
  const skills = oneLine(raw?.skills, 150).replaceAll('，', ',') || category.skills;
  // 模型可能把自我评价写成一句话而不是数组，两种都接受
  const introSentences = sentences(Array.isArray(raw?.selfIntro) ? raw.selfIntro : [raw?.selfIntro]);
  const gender = raw?.gender === '男' || raw?.gender === '女' ? raw.gender : '男';
  const seeker = {
    realName: uniqueName(raw?.realName, gender),
    gender,
    birthDate: /^\d{4}-\d{2}-\d{2}$/.test(raw?.birthDate ?? '') ? raw.birthDate : '1998-06-15',
    education,
    school: clip(raw?.school, 50) || '某理工大学',
    major: clip(raw?.major, 50) || '计算机科学与技术',
    workYears,
    city: CITIES.includes(raw?.city) ? raw.city : CITIES[index % CITIES.length],
    skills,
    selfIntro: introSentences.length ? introSentences.join('，') + '。' : `对${category.blurb}有浓厚兴趣，学习能力强，能快速上手新工具与新环境。`,
    workExperiences: experiences(raw?.workExperiences),
    projects: projects(raw?.projects),
  };
  seeker.resumeText = composeResumeText(category, seeker);
  seeker.repaired = !introSentences.length || !seeker.projects.length;
  return seeker;
}

// ---------- 组装数据 ----------
function buildApplications(jobs, seekers) {
  const jobsByCategory = groupBy(jobs, (job) => job.category);
  const applications = [];
  const interviews = [];
  for (const seeker of seekers) {
    const count = randInt(1, 3);
    const used = new Set();
    for (let n = 0; n < count; n++) {
      // 八成投本方向，两成投相近方向
      let candidates = jobsByCategory.get(seeker.category) ?? [];
      if (!chance(0.8)) {
        const related = RELATED[seeker.category] ?? [];
        const target = pick(related);
        if (target) {
          candidates = jobsByCategory.get(target) ?? [];
        }
      }
      const fresh = candidates.filter((job) => !used.has(job.id));
      if (fresh.length === 0) {
        continue;
      }
      const job = pick(fresh);
      used.add(job.id);
      const sameDirection = job.category === seeker.category;
      const status = weightedPick(APPLICATION_STATUS);
      const application = {
        seekerId: seeker.id,
        jobId: job.id,
        hrUserId: job.hrUserId,
        resumeId: seeker.resumeId,
        status,
        matchScore: sameDirection ? randInt(62, 95) : randInt(35, 68),
        matchSummary: sameDirection
          ? `技能与岗位要求重合度高，方向一致，有相关项目经历。`
          : `方向不完全一致，但有部分可迁移技能，需要补足岗位核心技能。`,
        coverLetter: `贵公司这个岗位与我的经历比较契合，希望能有机会进一步沟通。`,
        createdAt: pastDate(30),
      };
      applications.push(application);
      if (status === 'INTERVIEWING') {
        interviews.push({
          application, type: 'ONLINE', location: `https://meet.example.com/${pad(applications.length)}`,
          status: 'SCHEDULED', interviewTime: new Date(Date.now() + randInt(1, 7) * 86400000), remark: '线上面试，请提前 10 分钟进入会议室',
        });
      } else if (status === 'OFFER') {
        interviews.push({
          application, type: 'OFFLINE', location: '公司会议室', status: 'COMPLETED',
          interviewTime: pastDate(20, 3), remark: '面试表现良好',
        });
      }
    }
  }
  return { applications, interviews };
}

// ---------- 输出 SQL ----------
function renderSql(jobs, seekers, applications, interviews) {
  const out = [];
  out.push('-- ============================================================');
  out.push('-- 演示数据: 20 个职位类别的岗位、求职者、简历、投递与面试');
  out.push('-- 由 scripts/gen-dataset.mjs 生成，可重新生成但不要在已执行过的库上重复执行');
  out.push('-- 幂等性说明: 使用固定主键 INSERT，只能执行一次');
  out.push('-- ============================================================');
  out.push('USE smart_recruit;');
  out.push('');
  out.push('-- ---------- 岗位 ----------');
  out.push('INSERT INTO job (id, company_id, hr_user_id, title, category, city, salary_min, salary_max, job_type, education_req, experience_req, headcount, skills, description, requirements, status, view_count, created_at) VALUES');
  out.push(jobs.map((job) => `(${job.id}, ${job.companyId}, ${job.hrUserId}, ${sqlStr(job.title)}, ${sqlStr(job.category)}, ${sqlStr(job.city)}, ${job.salaryMin}, ${job.salaryMax}, ${sqlStr(job.jobType)}, ${sqlStr(job.educationReq)}, ${sqlStr(job.experienceReq)}, ${job.headcount}, ${sqlStr(job.skills)}, ${sqlStr(job.description)}, ${sqlStr(job.requirements)}, 'PUBLISHED', ${job.viewCount}, '${datetimeSql(job.createdAt)}')`).join(',\n') + ';');
  out.push('');
  out.push('-- ---------- 求职者账号（密码均为 123456） ----------');
  out.push('INSERT INTO sys_user (id, username, password, role, nickname, phone, email, status) VALUES');
  out.push(seekers.map((seeker) => `(${seeker.id}, 'seeker${seeker.id}', '${PASSWORD_HASH}', 'SEEKER', ${sqlStr(seeker.realName)}, '139${pad(seeker.id, 8)}', 'seeker${seeker.id}@example.com', 1)`).join(',\n') + ';');
  out.push('');
  out.push('-- ---------- 求职者档案 ----------');
  out.push('INSERT INTO seeker_profile (id, user_id, real_name, gender, birth_date, city, education, school, major, work_years, skills, self_intro) VALUES');
  out.push(seekers.map((seeker) => `(${seeker.id}, ${seeker.id}, ${sqlStr(seeker.realName)}, '${seeker.gender}', '${seeker.birthDate}', ${sqlStr(seeker.city)}, '${seeker.education}', ${sqlStr(seeker.school)}, ${sqlStr(seeker.major)}, ${seeker.workYears}, ${sqlStr(seeker.skills)}, ${sqlStr(seeker.selfIntro)})`).join(',\n') + ';');
  out.push('');
  out.push('-- ---------- 简历（原始文本与解析结果同时写入） ----------');
  out.push('INSERT INTO resume (id, seeker_id, file_name, file_type, raw_text, parsed_json, status, is_default) VALUES');
  out.push(seekers.map((seeker) => {
    const parsed = JSON.stringify({
      name: seeker.realName, phone: `139${pad(seeker.id, 8)}`, email: `seeker${seeker.id}@example.com`,
      education: seeker.education, school: seeker.school, major: seeker.major, workYears: seeker.workYears,
      skills: seeker.skills.split(',').map((skill) => skill.trim()).filter(Boolean), workExperience: seeker.workExperiences, summary: seeker.selfIntro,
    });
    return `(${seeker.resumeId}, ${seeker.id}, '简历-${seeker.realName}.txt', 'txt', ${sqlStr(seeker.resumeText)}, ${sqlStr(parsed)}, 'PARSED', 1)`;
  }).join(',\n') + ';');
  out.push('');
  out.push('-- ---------- 投递 ----------');
  out.push('INSERT INTO application (id, job_id, seeker_id, hr_user_id, resume_id, status, match_score, match_summary, cover_letter, created_at) VALUES');
  out.push(applications.map((application) => `(${application.id}, ${application.jobId}, ${application.seekerId}, ${application.hrUserId}, ${application.resumeId}, '${application.status}', ${application.matchScore}, ${sqlStr(application.matchSummary)}, ${sqlStr(application.coverLetter)}, '${datetimeSql(application.createdAt)}')`).join(',\n') + ';');
  out.push('');
  if (interviews.length > 0) {
    out.push('-- ---------- 面试 ----------');
    out.push('INSERT INTO interview (id, application_id, job_id, seeker_id, hr_user_id, interview_time, type, location, status, remark) VALUES');
    out.push(interviews.map((interview) => `(${interview.id}, ${interview.application.id}, ${interview.application.jobId}, ${interview.application.seekerId}, ${interview.application.hrUserId}, '${datetimeSql(interview.interviewTime)}', '${interview.type}', ${sqlStr(interview.location)}, '${interview.status}', ${sqlStr(interview.remark)})`).join(',\n') + ';');
  }
  return out.join('\n') + '\n';
}

// ---------- 主流程 ----------
async function main() {
  const args = process.argv.slice(2);
  const dryRun = args.includes('--dry-run');
  // --sample：只生成前两个类别的一小批并打印样例，用来在正式生成前检查模型写出来的内容
  const sample = args.includes('--sample');
  const useCheckpoint = !dryRun && !sample;
  const categories = sample ? CATEGORIES.slice(0, 2).map((category) => ({ ...category, jobs: 4, seekers: 2 })) : CATEGORIES;
  const outIndex = args.indexOf('--out');
  const outFile = outIndex > -1 ? resolve(args[outIndex + 1]) : resolve(ROOT, 'sql/expand_dataset.sql');
  const apiKey = SECRETS.LLM_API_KEY || SECRETS.DEEPSEEK_API_KEY || '';
  if (!dryRun && !apiKey) {
    console.error('没有配置大模型的 Key：请在 backend/secrets.env 里填 LLM_API_KEY（模板见 secrets.env.example；没有这个文件时读同名环境变量）。'
      + '填好后重新运行；只想检查脚本本身可以加 --dry-run --out <文件>。');
    process.exit(1);
  }
  if ((dryRun || sample) && outIndex === -1) {
    console.error('--dry-run 和 --sample 必须用 --out 指定输出文件，避免覆盖真实的 sql/expand_dataset.sql。');
    process.exit(1);
  }

  // 每个类别预先占好位置，大模型返回的顺序不影响主键
  const jobSlots = categories.map((category) => Array.from({ length: category.jobs }, () => null));
  const seekerSlots = categories.map((category) => Array.from({ length: category.seekers }, () => null));
  let repairedCount = 0;
  let progress = 0;
  // 断点续跑：每完成一批就写入检查点，中途被打断后重跑会跳过已完成的批次
  const checkpointFile = resolve(ROOT, 'sql/.gen-dataset.partial.json');
  let done = {};
  if (useCheckpoint && existsSync(checkpointFile)) {
    done = JSON.parse(readFileSync(checkpointFile, 'utf8'));
    console.error(`从检查点继续，已完成 ${Object.keys(done).length} 批`);
  }
  const saveCheckpoint = (key, items) => {
    done[key] = items;
    writeFileSync(checkpointFile, JSON.stringify(done), 'utf8');
  };

  /** 生成一批并写入 slots；已完成的批次直接从检查点恢复，缺失的条目用模板补齐 */
  const generate = async (category, key, system, prompt, indexes, normalize, slots, ci, field) => {
    if (!dryRun && !done[key]) {
      const data = await chatJson(apiKey, system, prompt);
      const saved = {};
      (data[field] ?? []).slice(0, indexes.length).forEach((raw, i) => {
        const item = normalize(raw, category, indexes[i]);
        slots[ci][indexes[i]] = item;
        saved[indexes[i]] = item;
        if (item.repaired) {
          repairedCount++;
        }
      });
      if (useCheckpoint) {
        saveCheckpoint(key, saved);
      }
    } else if (done[key]) {
      Object.entries(done[key]).forEach(([index, item]) => {
        slots[ci][index] = item;
        if (item.repaired) {
          repairedCount++;
        }
      });
    }
    indexes.forEach((index) => {
      slots[ci][index] ??= normalize(null, category, index);
    });
  };

  const tasks = [];
  categories.forEach((category, ci) => {
    chunk(jobSlots[ci].map((_, index) => index), JOB_BATCH).forEach((indexes) => {
      tasks.push(() => generate(category, `job:${ci}:${indexes[0]}`, JOB_SYSTEM, jobPrompt(category, indexes), indexes,
        normalizeJob, jobSlots, ci, 'jobs'));
    });
    chunk(seekerSlots[ci].map((_, index) => index), SEEKER_BATCH).forEach((indexes) => {
      tasks.push(() => generate(category, `seeker:${ci}:${indexes[0]}`, SEEKER_SYSTEM, seekerPrompt(category, indexes),
        indexes, normalizeSeeker, seekerSlots, ci, 'seekers'));
    });
  });
  if (!dryRun) {
    console.error(`使用模型 ${MODEL}（${BASE_URL}），共 ${tasks.length} 次调用`);
  }
  await runPool(tasks.map((task) => async () => {
    await task();
    if (!dryRun && ++progress % 5 === 0) {
      console.error(`进度 ${progress}/${tasks.length}`);
    }
  }), dryRun ? 1 : CONCURRENCY);
  if (useCheckpoint) {
    rmSync(checkpointFile, { force: true });
  }

  const jobs = [];
  const seekers = [];
  categories.forEach((category, ci) => {
    jobSlots[ci].forEach((job, index) => {
      const [companyId, hrUserId] = pick(COMPANIES);
      jobs.push({ ...job, id: 100 + jobs.length, category: category.name, companyId, hrUserId,
        headcount: randInt(1, 5), viewCount: randInt(20, 900), createdAt: pastDate(60), localIndex: index });
    });
    seekerSlots[ci].forEach((seeker) => {
      const id = 100 + seekers.length;
      seekers.push({ ...seeker, id, resumeId: id, category: category.name });
    });
  });
  const { applications, interviews } = buildApplications(jobs, seekers);
  applications.forEach((application, i) => { application.id = 100 + i; });
  interviews.forEach((interview, i) => { interview.id = 100 + i; });

  writeFileSync(outFile, renderSql(jobs, seekers, applications, interviews), 'utf8');
  console.log(`${dryRun ? '[dry-run] ' : ''}已写入 ${outFile}`);
  console.log(`岗位 ${jobs.length}，求职者 ${seekers.length}，投递 ${applications.length}，面试 ${interviews.length}，大模型调用 ${dryRun ? 0 : tasks.length} 次，字段被模板补全 ${dryRun ? '全部' : `${repairedCount} 处`}`);
  const summary = groupBy(jobs, (job) => job.category);
  console.log([...summary].map(([name, list]) => `${name} ${list.length}`).join(' | '));
  if (sample) {
    for (const job of jobs.slice(0, 3)) {
      console.log(`岗位样例：${job.title} | ${job.skills}\n  职责：${job.description}\n  要求：${job.requirements}`);
    }
    for (const seeker of seekers.slice(0, 2)) {
      console.log(`简历样例（${seeker.category}，工作 ${seeker.workYears} 年，共 ${seeker.resumeText.length} 字）：\n${seeker.resumeText.replace(/\n/g, '\n  ')}`);
    }
    const jobLengths = jobs.map((job) => job.description.length + job.requirements.length);
    console.log(`职责+要求的平均字数：${Math.round(jobLengths.reduce((sum, value) => sum + value, 0) / jobLengths.length)}`);
  }
}

main().catch((error) => {
  console.error(error.message);
  process.exit(1);
});
