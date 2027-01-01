// 渲染检查：把 uni-app 页面的脚本和模板原样取出来，用 Vue 的服务端渲染跑一遍，
// 核对在“大模型结果 / 本地规则结果 / 还在计算 / 旧数据 / 筛选后没有结果”各种情况下页面上实际出现的文字，
// 以及 utils/paging.js 的分页逻辑，和智能助手组件（components/assistant/assistant.vue，和页面一样取脚本和模板）。
// 它替代不了 HBuilderX 里的真机效果（样式、平台差异看不到），
// 但模板表达式和辅助函数是真的执行了。用法：node render-check.mjs
import { createRequire } from 'node:module';
import { readFileSync, writeFileSync, mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { pathToFileURL } from 'node:url';
import { vueModules, frontend } from './paths.mjs';

const require = createRequire(join(vueModules(), 'x.js'));
const { parse } = require('@vue/compiler-sfc');
const { createSSRApp, reactive, nextTick } = require('vue');
const { renderToString } = require('vue/server-renderer');
const formatUrl = pathToFileURL(join(frontend, 'utils', 'format.js')).href;
const uiUrl = pathToFileURL(join(frontend, 'utils', 'ui.js')).href;
const pagingUrl = pathToFileURL(join(frontend, 'utils', 'paging.js')).href;

const scratch = mkdtempSync(join(tmpdir(), 'recruit-render-'));
const warnings = [];
// 本地存储里 token 有值：登录后的页面按“已登录”渲染（智能助手的悬浮入口只在登录后显示）。
// 个别用例要“没登录”，在用例里写 storage: { token: '' }
const defaultStorage = (key) => (key === 'token' ? 'test-token' : '');
globalThis.uni = {
    navigateTo() {},
    showToast() {},
    showModal() {},
    getStorageSync: defaultStorage
};

// 请求函数默认都不返回，页面就停在初始状态，数据由各个用例自己塞进去；行为用例会让其中某个按它指定的来。
// loadAiStatus（utils/ai-status.js）也是一次请求，同样当成请求函数
const stubs = ['get', 'getSilent', 'post', 'put', 'del', 'uploadResume', 'requireLogin', 'doLogout', 'updateUser', 'clearAuth', 'loadAiStatus'];
writeFileSync(join(scratch, 'stubs.mjs'), stubs
    .map((name) => `export const ${name} = (...args) => (globalThis.__stub && globalThis.__stub.${name}) ? globalThis.__stub.${name}(...args) : new Promise(() => {});`)
    .concat('export const TIMEOUT = 15000;', 'export const AI_TIMEOUT = 120000;')
    .join('\n'), 'utf8');

const pages = new Map();
async function loadPage(relative) {
    if (pages.has(relative)) return pages.get(relative);
    const file = join(frontend, relative);
    const { descriptor, errors } = parse(readFileSync(file, 'utf8'), { filename: file });
    if (errors.length) throw new Error(relative + ': ' + errors.map((e) => e.message).join('; '));
    let script = descriptor.script.content;
    const fromFormat = new Set();
    const fromUi = new Set();
    const fromPaging = new Set();
    const fromStubs = new Set();
    script = script.replace(/^[ \t]*import[ \t]*\{([^}]*)\}[ \t]*from[ \t]*'([^']+)';?[ \t]*$/gm, (line, names, source) => {
        for (const name of names.split(',').map((s) => s.trim()).filter(Boolean)) {
            if (source.endsWith('format.js')) fromFormat.add(name);
            else if (source.endsWith('ui.js')) fromUi.add(name);
            else if (source.endsWith('paging.js')) fromPaging.add(name);
            else if (source.endsWith('request.js') || source.endsWith('auth.js') || source.endsWith('ai-status.js')) fromStubs.add(name);
            else throw new Error(relative + ': 未处理的 import ' + source);
        }
        return '';
    });
    if (/^[ \t]*import[ \t]/m.test(script)) throw new Error(relative + ': 有没处理掉的 import');
    const head = [
        `import * as __fmt from ${JSON.stringify(formatUrl)};`,
        `import * as __ui from ${JSON.stringify(uiUrl)};`,
        `import * as __paging from ${JSON.stringify(pagingUrl)};`,
        `import { ${[...fromStubs].join(', ')} } from './stubs.mjs';`,
        `const { ${[...fromFormat].join(', ')} } = __fmt;`,
        `const { ${[...fromUi].join(', ')} } = __ui;`,
        `const { ${[...fromPaging].join(', ')} } = __paging;`
    ].join('\n');
    const modulePath = join(scratch, relative.replace(/[\\/]/g, '_') + '.mjs');
    writeFileSync(modulePath, head + '\n' + script + '\n', 'utf8');
    const component = (await import(pathToFileURL(modulePath).href)).default;
    pages.set(relative, { ...component, template: descriptor.template.content });
    return pages.get(relative);
}

function pad(n) { return String(n).padStart(2, '0'); }

/** 后端的 LocalDateTime 序列化成不带时区的 ISO 串（如 2026-12-25T09:00:00），按本地时间拼一个“刚刚” */
function localIso(date) {
    return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}T${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`;
}

async function render(relative, data) {
    const base = await loadPage(relative);
    const app = createSSRApp({ ...base, data: () => ({ ...base.data(), ...data }) });
    app.config.compilerOptions.isCustomElement = (tag) => !['template', 'slot', 'component'].includes(tag);
    app.config.warnHandler = (message) => warnings.push(relative + ': ' + message);
    const html = await renderToString(app);
    return html
        // 注释不显示在页面上；正式构建里本来就会被去掉
        .replace(/<!--.*?-->/g, '')
        // class 的先后顺序对样式没有影响，统一排好序再比对
        .replace(/class="([^"]*)"/g, (match, names) => `class="${names.split(' ').sort().join(' ')}"`)
        .replace(/\s+/g, ' ');
}

const RULE_NOTE = { source: 'RULE', fallbackReason: 'NOT_CONFIGURED' };
const ERROR_NOTE = { source: 'RULE', fallbackReason: 'MODEL_ERROR' };
const MODEL_NOTE = { source: 'MODEL', model: 'deepseek-chat' };
const old = '2026-12-01T09:00:00';
const fresh = localIso(new Date());
/** 几天后（负数是几天前）的某个时刻，按本地时间拼一个 ISO 串 */
function inDays(days, h, m) {
    const d = new Date();
    d.setDate(d.getDate() + days);
    d.setHours(h, m, 0, 0);
    return localIso(d);
}
const job = { id: 1, title: 'Java 后端', city: '北京', salaryMin: 10, salaryMax: 20, jobType: '全职', skills: 'Java,MySQL', status: 'PUBLISHED', viewCount: 3, createdAt: old };
const question = (source) => ({ id: 1, category: '技术', content: '说说 JVM', source, referenceAnswer: '略', sort: 1 });
// AI 评价的定位：分数是大模型给的还是本地规则给的，评价卡里都写明它只是辅助（措辞里不带“AI”，本地规则的评价卡里不该出现这两个字）
const ADVISORY = '这份评价只作辅助参考：分数和依据帮面试官更快找到该核实的地方，是否录用以面试官的判断为准';

const PANEL = {
  total: 352,
  education: [{ value: '不限', label: '无学历要求', count: 120 }, { value: '大专', label: '大专', count: 30 }, { value: '本科', label: '本科', count: 200 },
    { value: '硕士', label: '硕士', count: 2 }, { value: '博士', label: '博士', count: 0 }],
  experience: [{ value: 'fresh', label: '在校生 / 应届生', count: 40 }, { value: 'year1', label: '一年以上', count: 100 }, { value: 'any', label: '无需经验', count: 212 }],
  salary: [{ value: 'lt10', label: '10K 以下', count: 50 }, { value: '10-20', label: '10–20K', count: 150 }, { value: '20-30', label: '20–30K', count: 100 },
    { value: 'gt30', label: '30K 以上', count: 52 }],
  nature: [{ value: '外资', label: '外资', count: 67 }, { value: '国企', label: '国企', count: 63 }, { value: '民营', label: '民营', count: 222 },
    { value: '政府机关', label: '政府机关', count: 0 }, { value: '事业单位', label: '事业单位', count: 0 }]
};
const AI_UP = { agentService: 'UP', configSource: 'file',
  chat: { configured: true, model: 'glm-5.2', provider: 'open.bigmodel.cn' },
  embedding: { configured: true, model: 'embedding-3', provider: 'open.bigmodel.cn' } };
const ASSISTANT = 'components/assistant/assistant.vue';
// 智能助手的一个对话：两问两答。第二句退回了本地规则（限流）
const assistantView = {
  conversation: { id: 7, title: '我投了哪些岗位', messageCount: 4 },
  suggestions: ['我投了哪些岗位？', '我接下来有几场面试？'],
  messages: [
    { id: 1, role: 'USER', content: '我投了哪些岗位' },
    { id: 2, role: 'ASSISTANT', content: '你投了 2 个岗位。', tool: 'my_applications', toolLabel: '我的投递', source: 'MODEL',
      createdAt: '2026-12-30T10:00:00', aiMeta: { source: 'MODEL', model: 'glm-5.2', fallbackReason: null } },
    { id: 3, role: 'USER', content: '我接下来有几场面试' },
    { id: 4, role: 'ASSISTANT', content: '你接下来有 1 场面试。', tool: 'my_interviews', toolLabel: '我的面试', source: 'RULE',
      createdAt: '2026-12-30T10:01:00', aiMeta: { source: 'RULE', model: null, fallbackReason: 'RATE_LIMITED' } }
  ]
};
// 接了智能助手悬浮入口的页面（登录、注册、文字面试页不接：那几页不打扰）
const ASSISTANT_PAGES = ['admin/applications', 'admin/companies', 'admin/home', 'admin/interviews', 'admin/jobs', 'admin/talents', 'admin/users',
  'common/messages', 'hr/applicant-detail', 'hr/applications', 'hr/company', 'hr/home', 'hr/interview-detail', 'hr/interviews', 'hr/jobs',
  'hr/stats', 'hr/talent-pool', 'seeker/applications', 'seeker/home', 'seeker/interviews', 'seeker/job-detail', 'seeker/profile', 'seeker/resume'];
const EVALUATION = { overallScore: 78, suggestion: '建议录用', summary: '基础扎实', dimensions: { 专业能力: 80 }, source: 'MODEL' };
const INTERVIEW = { status: 'COMPLETED', applicationId: 1 };
const cases = [
    { page: 'pages/seeker/home.vue', name: '推荐：本地规则（未配置 Key）',
      data: { tab: 'rec', recMeta: RULE_NOTE, recs: [{ ...job, jobId: 1, score: 80, reason: '技能重合' }] },
      has: ['岗位智能推荐（本地规则）', '未配置大模型，以下内容由本地规则计算', '>规则</text>'],
      lacks: ['AI 岗位智能推荐', '由大模型为你精准匹配', '>AI</text>'] },
    { page: 'pages/seeker/home.vue', name: '推荐：大模型',
      data: { tab: 'rec', recMeta: MODEL_NOTE, recs: [{ ...job, jobId: 1, score: 80, reason: '技能重合' }] },
      has: ['AI 岗位智能推荐', '由大模型为你精准匹配岗位', '>AI</text>'],
      lacks: ['本地规则', '>规则</text>'] },
    { page: 'pages/seeker/home.vue', name: '推荐：来源未知（加载中 / 旧数据）',
      data: { tab: 'rec', recMeta: {}, recs: [] },
      has: ['岗位智能推荐', '基于你的简历与技能画像为你挑选岗位'],
      lacks: ['AI 岗位智能推荐', '由大模型', '>AI</text>', '>规则</text>', '在招岗位里选出'] },
    { page: 'pages/seeker/home.vue', name: '推荐：带召回说明（向量化）',
      data: { tab: 'rec', recMeta: MODEL_NOTE, recRecall: { directions: ['后端开发'], total: 423, pool: 60, recalled: 10, method: 'vector' },
              recs: [{ ...job, jobId: 1, score: 80, reason: '技能重合' }] },
      has: ['按你的技能方向（后端开发）从 423 个在招岗位里选出 10 个再排序'] },
    { page: 'pages/seeker/home.vue', name: '推荐：推不出技能方向时的召回说明',
      data: { tab: 'rec', recMeta: RULE_NOTE, recRecall: { directions: [], total: 423, recalled: 10, method: 'rule' }, recs: [] },
      has: ['没有推断出技能方向，从 423 个在招岗位里选出 10 个再排序'],
      lacks: ['按你的技能方向'] },

    // ---- 借鉴《应届生求职》App：城市快捷筛选、下一场面试、岗位新鲜度、最近搜索 ----
    { page: 'pages/seeker/home.vue', name: '首页：城市快捷筛选（选中上海）',
      data: { city: '上海' },
      has: ['class="chip">全部城市</text>', 'class="active chip">上海</text>', 'class="chip">北京</text>', 'class="chip">武汉</text>'],
      count: [['class="active chip">上海</text>', 1]] },
    { page: 'pages/seeker/home.vue', name: '首页：默认不限城市，没有待参加的面试和搜索记录时不显示这两块',
      data: {},
      has: ['class="active chip">全部城市</text>'],
      lacks: ['下一场面试', '>最近</text>'] },
    { page: 'pages/seeker/home.vue', name: '首页：选了城市但没有岗位',
      data: { city: '武汉', jobs: [], total: 0 },
      has: ['武汉暂时没有在招岗位', '看看其它城市或类别，或者清除筛选', '>看全部岗位</button>'] },
    { page: 'pages/seeker/home.vue', name: '首页：选了职位类别但没有岗位',
      data: { category: '区块链', categories: ['后端开发', '区块链'], jobs: [], total: 0 },
      has: ['区块链暂时没有在招岗位', 'class="active cat-tile"', '>看全部岗位</button>'] },
    { page: 'pages/seeker/home.vue', name: '首页：职位类别快捷入口（选了前端开发，“全部”不再高亮）',
      data: { category: '前端开发', categories: ['后端开发', '前端开发', '算法'] },
      has: ['📂', '>全部</text>', '⚙️', '>后端开发</text>', '🖥️', '>前端开发</text>', '🧠', '>算法</text>'],
      // 只有“前端开发”这一格是选中的
      count: [['class="active cat-tile"', 1], ['class="cat-tile"', 3]] },
    { page: 'pages/seeker/home.vue', name: '首页：类别列表还没返回时只有“全部”',
      data: { categories: [] },
      count: [['class="active cat-tile"', 1], ['>全部</text>', 1]] },
    { page: 'pages/seeker/home.vue', name: '首页：岗位卡片上的投递人数',
      data: { jobs: [{ ...job, applicationCount: 12, viewCount: 345, createdAt: old }, { ...job, id: 2, title: '另一个岗位', applicationCount: 0, viewCount: 0, createdAt: old }] },
      has: ['📮 12 人投递 · 👀 345 次浏览 · 2026-12-01 发布', '📮 0 人投递 · 👀 0 次浏览'] },
    { page: 'pages/seeker/home.vue', name: '首页：关键词和城市都没筛到',
      data: { city: '武汉', keyword: 'Haskell', jobs: [], total: 0 },
      has: ['没有找到匹配的岗位', '>清除筛选</button>'],
      lacks: ['清除搜索'] },
    { page: 'pages/seeker/home.vue', name: '首页：有待参加的面试时，提示最近的一场',
      data: { interviews: [
          { id: 3, status: 'COMPLETED', interviewTime: inDays(-2, 10, 0), jobTitle: '已面完的岗位', type: 'ONLINE', location: '' },
          { id: 2, status: 'SCHEDULED', interviewTime: inDays(3, 15, 30), jobTitle: '三天后的岗位', type: 'OFFLINE', location: '上海市浦东新区' },
          { id: 1, status: 'SCHEDULED', interviewTime: inDays(1, 14, 0), jobTitle: 'Java 后端', companyName: '星辰科技', type: 'ONLINE', location: '腾讯会议 123-456-789' }] },
      has: ['下一场面试', '明天 14:00', 'Java 后端', '💻 线上面试 · 星辰科技', '腾讯会议 123-456-789', '之后还有 1 场'],
      count: [['class="date-tile"', 1]],
      lacks: ['三天后的岗位', '已面完的岗位'] },
    { page: 'pages/seeker/home.vue', name: '首页：面试都已结束或已取消时不显示日程卡片',
      data: { interviews: [
          { id: 3, status: 'COMPLETED', interviewTime: inDays(2, 10, 0), jobTitle: '已完成的岗位' },
          { id: 4, status: 'CANCELLED', interviewTime: inDays(2, 10, 0), jobTitle: '已取消的岗位' }] },
      lacks: ['下一场面试'] },
    { page: 'pages/seeker/home.vue', name: '首页：岗位卡片——发布不到三天标“新”并写几天前发布，实习岗位单独标出来',
      data: { total: 2, jobs: [
          { ...job, id: 1, title: 'Java 后端实习生', jobType: '实习', category: '后端开发', createdAt: localIso(new Date(Date.now() - 26 * 3600000)) },
          { ...job, id: 2, title: 'Java 后端', createdAt: old }] },
      has: ['fresh tag tag-green">新</text>Java 后端实习生', '1 天前发布', 'tag-orange">实习</text>', '2026-12-01 发布', 'tag-gray">后端开发</text>'],
      count: [['tag-green">新</text>', 1], ['tag-orange">实习</text>', 1]],
      lacks: ['>新</text>Java 后端</view>'] },
    { page: 'pages/seeker/home.vue', name: '首页：最近搜索',
      data: { history: ['Java', '前端'], keyword: '前端' },
      has: ['>最近</text>', 'class="chip">Java</text>', 'class="active chip">前端</text>', '>清空</text>', '>热门</text>'] },

    // ---- 大模型接入状态胶囊、筛选小窗、推荐的生成时间、岗位卡片上的公司性质 ----
    { page: 'pages/seeker/home.vue', name: '首页：大模型状态胶囊——连着 glm-5.2',
      data: { aiStatus: { text: 'glm-5.2', level: 'model' } },
      has: ['class="ai-pill ai-pill-model"', '<text class="ai-pill-text">glm-5.2</text>'], lacks: ['本地规则', '智能服务未运行'] },
    { page: 'pages/seeker/home.vue', name: '首页：大模型状态胶囊——没配 Key，现在是本地规则',
      data: { aiStatus: { text: '本地规则', level: 'rule' } }, has: ['class="ai-pill ai-pill-rule"', '>本地规则</text>'], lacks: ['ai-pill-model', 'ai-pill-down'] },
    { page: 'pages/seeker/home.vue', name: '首页：大模型状态胶囊——智能服务没在运行',
      data: { aiStatus: { text: '智能服务未运行', level: 'down' } }, has: ['class="ai-pill ai-pill-down"', '>智能服务未运行</text>'], lacks: ['ai-pill-model', 'ai-pill-rule'] },
    { page: 'pages/seeker/home.vue', name: '首页：状态还没拿到时胶囊里是空的，不先替结果做保证',
      data: {}, has: ['class="ai-pill ai-pill-"', '<text class="ai-pill-text"></text>'], lacks: ['ai-pill-model', 'ai-pill-rule', 'ai-pill-down'] },
    { page: 'pages/seeker/home.vue', name: '首页：推荐的标题里写明模型名；从缓存里拿的推荐写几分钟前生成，可以换一批',
      data: { tab: 'rec', recMeta: MODEL_NOTE, recs: [{ ...job, jobId: 1, score: 80, reason: '技能重合' }], recCached: true, recGeneratedAt: Date.now() - 5 * 60000 },
      has: ['AI 岗位智能推荐 · deepseek-chat', '5 分钟前生成', '>换一批</text>'], lacks: ['正在重新生成'] },
    { page: 'pages/seeker/home.vue', name: '首页：刚生成的推荐不写生成时间，也不给“换一批”',
      data: { tab: 'rec', recMeta: MODEL_NOTE, recs: [{ ...job, jobId: 1, score: 80, reason: '技能重合' }], recCached: false, recGeneratedAt: Date.now() },
      has: ['AI 岗位智能推荐 · deepseek-chat'], lacks: ['分钟前生成', '>换一批</text>'] },
    { page: 'pages/seeker/home.vue', name: '首页：筛选入口；没选条件时和城市一样是普通样式',
      data: {}, has: ['⚙ 筛选</text>', 'class="chip filter-chip"'], lacks: ['filter-chip on', 'fchip', '清空筛选'] },
    { page: 'pages/seeker/home.vue', name: '首页：已生效的筛选词条（学历、公司性质）用另一种样式，入口上写选了几项',
      data: { filterPanel: PANEL, filters: { education: '本科', experience: '', salary: '', nature: '国企' } },
      has: ['class="chip filter-chip on"', '⚙ 筛选 · 2', 'class="fchip">本科 ✕</text>', 'class="fchip">国企 ✕</text>', '>清空筛选</text>'],
      count: [['class="fchip"', 2]] },
    { page: 'pages/seeker/home.vue', name: '首页：筛选条件的接口没返回时，词条用本地的文字',
      data: { filters: { education: '', experience: 'fresh', salary: 'lt10', nature: '' } },
      has: ['class="fchip">在校生 / 应届生 ✕</text>', 'class="fchip">10K 以下 ✕</text>'] },
    { page: 'pages/seeker/home.vue', name: '首页：筛选条件把岗位筛没了',
      data: { filterPanel: PANEL, filters: { education: '博士', experience: '', salary: '', nature: '' }, jobs: [], total: 0 },
      has: ['没有符合筛选条件的岗位', '放宽一点筛选条件，或者清除筛选', '>看全部岗位</button>'] },
    { page: 'pages/seeker/home.vue', name: '首页：筛选小窗——四组条件、每项的岗位数、没有岗位的选项变灰',
      data: { showFilter: true, filterPanel: PANEL, draftFilters: { education: '本科', experience: '', salary: '10-20', nature: '' } },
      has: ['筛选岗位', '当前范围内共 352 个在招岗位', '>学历</view>', '>工作年限</view>', '>薪资范围</view>', '>公司性质</view>',
        'class="active chip">本科<text class="chip-count">200</text></text>', 'class="active chip">10–20K<text class="chip-count">150</text></text>',
        'class="chip">不限<', '在校生 / 应届生<text class="chip-count">40</text>', 'class="chip disabled">博士<text class="chip-count">0</text></text>',
        'class="chip disabled">政府机关<text class="chip-count">0</text></text>', '>重置</button>', '>查看岗位</button>'],
      count: [['class="chip">不限</text>', 2], ['class="active chip">不限</text>', 2], ['chip disabled', 3]] },
    { page: 'pages/seeker/home.vue', name: '首页：筛选小窗——岗位数还没统计出来',
      data: { showFilter: true, filterPanel: null }, has: ['正在统计各条件的岗位数…', '>学历</view>'], lacks: ['chip-count', 'chip disabled'] },
    { page: 'pages/seeker/home.vue', name: '首页：岗位卡片上的公司性质',
      data: { jobs: [{ ...job, companyNature: '国企', category: '后端开发' }, { ...job, id: 2, title: '没有性质' }] },
      has: ['tag-purple">国企</text>', 'tag-gray">后端开发</text>'], count: [['tag-purple', 1]] },
    { page: 'pages/hr/home.vue', name: 'HR 首页：大模型状态胶囊',
      data: { aiStatus: { text: 'glm-5.2', level: 'model' } }, has: ['class="ai-pill ai-pill-model"', '>glm-5.2</text>', '企业 HR'] },
    { page: 'pages/admin/home.vue', name: '管理员首页：默认不展开接入详情',
      data: { aiStatus: { text: 'glm-5.2', level: 'model' } }, has: ['class="ai-pill ai-pill-model"'], lacks: ['>大模型接入</view>', '测试连接'] },
    { page: 'pages/admin/home.vue', name: '管理员首页：点开的接入详情（还没测试连接）',
      data: { aiStatus: { text: 'glm-5.2', level: 'model' }, aiStatusRaw: AI_UP, showAiPanel: true },
      has: ['>大模型接入</view>', '>收起</text>', '>对话模型</text><text class="ai-v">glm-5.2（open.bigmodel.cn）</text>',
        '>向量化模型</text><text class="ai-v">embedding-3（open.bigmodel.cn）</text>', '>配置来源</text><text class="ai-v">backend/secrets.env</text>',
        '>测试连接</button>', '各发一句很短的话给对话模型和向量化模型，几乎不花额度'],
      lacks: ['没有在运行', '连通 ·', '连不上 ·', '>未配置</text>'] },
    { page: 'pages/admin/home.vue', name: '管理员首页：测试连接的结果——对话模型通了，向量化模型被限流',
      data: { aiStatus: { text: 'glm-5.2', level: 'model' }, aiStatusRaw: AI_UP, showAiPanel: true,
        aiTest: { chat: { ok: true, latencyMs: 812, reply: '正常', replyModel: 'glm-5.2' }, embedding: { ok: false, latencyMs: 30000, error: '大模型服务调用失败：HTTP 429' } } },
      has: ['class="ai-ok ai-v">连通 · 812 ms · 回复“正常”</text>', 'class="ai-bad ai-v">连不上 · 30000 ms · 大模型服务调用失败：HTTP 429</text>'] },
    { page: 'pages/admin/home.vue', name: '管理员首页：智能服务没在运行',
      data: { aiStatus: { text: '智能服务未运行', level: 'down' }, aiStatusRaw: { agentService: 'DOWN' }, showAiPanel: true },
      has: ['class="ai-pill ai-pill-down"', '智能服务（agent-service）没有在运行', '对话模型</text><text class="ai-v">未配置</text>', '>未读取到任何配置</text>'] },
    { page: 'pages/admin/home.vue', name: '管理员首页：只配了对话模型',
      data: { aiStatus: { text: 'glm-5.2', level: 'model' }, aiStatusRaw: { agentService: 'UP', configSource: 'env', chat: AI_UP.chat, embedding: { configured: false } }, showAiPanel: true },
      has: ['>向量化模型</text><text class="ai-v">未配置</text>', '>配置来源</text><text class="ai-v">环境变量</text>'] },
    { page: 'pages/hr/company.vue', name: '企业信息：公司性质五项可选，预览里跟着变',
      data: { form: { name: '星辰科技', nature: '国企', industry: '互联网', scale: '', city: '', address: '', website: '', description: '' } },
      has: ['公司性质', 'class="active chip">国企</text>', 'class="chip">外资</text>', 'class="chip">民营</text>', 'class="chip">政府机关</text>', 'class="chip">事业单位</text>',
        'tag-purple">国企</text>', 'tag-gray">互联网</text>'],
      lacks: ['行业 · 规模 · 城市'] },
    { page: 'pages/hr/company.vue', name: '企业信息：没选公司性质时不显示这一项',
      data: { form: { name: '星辰科技', nature: '', industry: '', scale: '', city: '', address: '', website: '', description: '' } },
      has: ['行业 · 规模 · 城市'], lacks: ['tag-purple'] },

    { page: 'pages/hr/jobs.vue', name: '岗位管理：类别下拉和岗位卡片上的类别',
      data: { filter: 'ALL', showForm: true, editingId: null, categories: ['后端开发', '前端开发', '测试'],
              form: { title: 'Java 后端', category: '后端开发', city: '杭州', jobType: '全职', educationReq: '本科', experienceReq: '1-3年', headcount: '1', status: 'PUBLISHED' },
              list: [
                  { id: 1, title: 'Java 后端开发', category: '后端开发', city: '杭州', salaryMin: 12, salaryMax: 20, jobType: '全职', headcount: 2, viewCount: 5, status: 'PUBLISHED', skills: 'Java' },
                  { id: 2, title: '没选类别的岗位', category: null, city: '北京', salaryMin: 10, salaryMax: 15, jobType: '全职', headcount: 1, viewCount: 0, status: 'DRAFT', skills: '' }] },
      has: ['职位类别', 'input picker">后端开发<text class="picker-caret">▾</text></view>', 'job-cat tag tag-gray">后端开发</text>Java 后端开发'],
      count: [['job-cat tag tag-gray">', 1]],
      lacks: ['请选择（不选时按岗位技能推断）'] },
    { page: 'pages/hr/jobs.vue', name: '岗位管理：没选类别时的提示；类别列表还没加载出来',
      data: { filter: 'ALL', showForm: true, editingId: null, categories: [],
              form: { title: '', category: '', city: '', jobType: '全职', educationReq: '本科', experienceReq: '不限', headcount: '1', status: 'PUBLISHED' },
              list: [] },
      has: ['请选择（不选时按岗位技能推断）'] },
    { page: 'pages/hr/jobs.vue', name: '岗位管理：岗位介绍的表单和 AI 整理按钮',
      data: { filter: 'ALL', showForm: true, editingId: 7, categories: [], generating: false, draftNote: '',
              form: { title: 'Java 后端', category: '', city: '', jobType: '全职', educationReq: '本科', experienceReq: '1-3年', headcount: '1', status: 'PUBLISHED',
                      highlights: '招聘SaaS平台后端开发\n微服务架构搭建', keywords: 'Java, Spring Boot', lookingFor: '你应有 1-3 年 Java 开发经验。',
                      responsibilities: '负责后端服务的设计与开发', detailSource: 'MODEL' },
              list: [] },
      has: ['AI 整理岗位介绍', '点上面的按钮，让 AI 按已填的岗位内容整理',
            '职位亮点（每行一条，最多 5 条）', '招聘SaaS平台后端开发 微服务架构搭建',
            '关键词（用逗号分隔，最多 8 个）', 'input class="input" value="Java, Spring Boot"',
            '我们在找谁？', '你应有 1-3 年 Java 开发经验。', '关键职责（每行一条，最多 5 条）', '<textarea class="textarea" maxlength="400">负责后端服务的设计与开发</textarea>'],
      count: [['AI 整理岗位介绍', 1]],
      lacks: ['已由大模型整理'] },
    { page: 'pages/hr/jobs.vue', name: '岗位管理：AI 整理之后的提示',
      data: { filter: 'ALL', showForm: true, editingId: null, categories: [], generating: false,
              draftNote: '已由大模型整理，请逐条核对、修改后再保存；不改的话详情页会标“AI 整理”',
              form: { title: 'Java 后端', category: '', city: '', jobType: '全职', educationReq: '本科', experienceReq: '不限', headcount: '1', status: 'PUBLISHED',
                      highlights: '招聘SaaS平台后端开发', keywords: '', lookingFor: '', responsibilities: '', detailSource: 'MODEL' },
              list: [] },
      has: ['已由大模型整理，请逐条核对、修改后再保存'],
      lacks: ['点上面的按钮'] },
    { page: 'pages/hr/jobs.vue', name: '岗位管理：没配大模型时只拆分了职责',
      data: { filter: 'ALL', showForm: true, editingId: null, categories: [], generating: false,
              draftNote: '未配置大模型，只按句子拆分了岗位职责，其余几项请自己填写',
              form: { title: 'Java 后端', category: '', city: '', jobType: '全职', educationReq: '本科', experienceReq: '不限', headcount: '1', status: 'PUBLISHED',
                      highlights: '', keywords: '', lookingFor: '', responsibilities: '负责后端服务的设计与开发', detailSource: 'RULE' },
              list: [] },
      has: ['未配置大模型，只按句子拆分了岗位职责'],
      lacks: ['已由大模型整理', '点上面的按钮'] },

    { page: 'pages/seeker/job-detail.vue', name: '岗位详情匹配：本地规则（调用失败）',
      data: { job, resumes: [{ id: 2, fileName: 'a.pdf', isDefault: 1 }], matchResult: { score: 80, summary: '技能匹配 2/3', highlights: ['Java'], gaps: ['Redis'], aiMeta: ERROR_NOTE } },
      has: ['智能匹配（本地规则）', '大模型调用失败，以下内容由本地规则计算'],
      lacks: ['AI 智能匹配', 'AI 自动解析'] },
    { page: 'pages/seeker/job-detail.vue', name: '岗位详情匹配：大模型（标题里写模型名）',
      data: { job: { ...job, companyNature: '民营' }, resumes: [], matchResult: { score: 80, summary: '技能匹配 3/3', highlights: ['Java'], gaps: [], aiMeta: MODEL_NOTE } },
      has: ['AI 智能匹配 · deepseek-chat', 'tag-purple">民营</text>'],
      lacks: ['本地规则', '大模型调用失败'] },
    { page: 'pages/seeker/job-detail.vue', name: '岗位详情：企业没填公司性质时不显示这一项',
      data: { job, resumes: [] }, lacks: ['tag-purple'] },
    { page: 'pages/seeker/job-detail.vue', name: '岗位详情：没有岗位介绍的岗位（只显示原文）',
      data: { job: { ...job, highlights: [], keywords: [], lookingFor: '', responsibilities: '' }, resumes: [] },
      has: ['<text class="sec-bar"></text>岗位职责', '<text class="sec-bar"></text>任职要求'],
      lacks: ['岗位介绍', '查看岗位描述原文', '由招聘方填写'] },
    { page: 'pages/seeker/job-detail.vue', name: '岗位详情：AI 整理的岗位介绍（原文收起）',
      data: { job: { ...job, highlights: ['招聘SaaS平台后端开发', '微服务架构搭建'], keywords: ['Java', 'Spring Boot', '微服务'],
                     lookingFor: '你应有 1-3 年 Java 开发经验。', responsibilities: ['负责后端服务的设计与开发', '参与微服务架构搭建'],
                     detailSource: 'MODEL', companyAddress: '杭州市西湖区文三路 100 号' },
              resumes: [] },
      has: ['岗位介绍', 'tag-gray">AI 整理</text>', '由大模型根据岗位原文整理',
            '职位亮点', 'highlight-mark">✦</text><text class="flex1">招聘SaaS平台后端开发</text>',
            '>关键词</view>', 'tag tag-keyword">Spring Boot</text>',
            '我们在找谁？', '你应有 1-3 年 Java 开发经验。',
            '关键职责', 'resp-no">2</text><text class="flex1">参与微服务架构搭建</text>',
            '查看岗位描述原文 ▾', '📍 杭州市西湖区文三路 100 号'],
      count: [['岗位介绍', 1]],
      lacks: ['<text class="sec-bar"></text>岗位职责', '<text class="sec-bar"></text>任职要求', '收起岗位描述原文', '本地规则整理', '由招聘方填写'] },
    { page: 'pages/seeker/job-detail.vue', name: '岗位详情：本地规则整理（只有拆开的职责），原文展开',
      data: { job: { ...job, description: '负责服务端开发', highlights: [], keywords: [], lookingFor: '',
                     responsibilities: ['负责服务端开发'], detailSource: 'RULE' },
              showRaw: true, resumes: [] },
      has: ['tag-gray">本地规则整理</text>', '大模型不可用，这里只按句子拆分了岗位职责',
            'resp-no">1</text><text class="flex1">负责服务端开发</text>', '收起岗位描述原文 ▴',
            '<text class="sec-bar"></text>岗位职责', '<text class="sec-bar"></text>任职要求'],
      count: [['负责服务端开发', 2]],
      lacks: ['职位亮点', '关键词', '我们在找谁', 'AI 整理', '由大模型'] },
    { page: 'pages/seeker/job-detail.vue', name: '岗位详情：招聘方自己填的岗位介绍（没有来源标记）',
      data: { job: { ...job, highlights: ['团队氛围好'], keywords: [], lookingFor: '', responsibilities: [], detailSource: null }, resumes: [] },
      has: ['由招聘方填写', '团队氛围好', '查看岗位描述原文 ▾'],
      lacks: ['AI 整理', '本地规则整理', '由大模型', '大模型不可用', '我们在找谁', '关键职责', '>关键词</view>'] },
    { page: 'pages/seeker/job-detail.vue', name: '岗位详情：原文很长时先折叠，点“查看全部”展开',
      data: { job: { ...job, description: Array(9).fill('负责服务端接口的设计、开发和维护工作').join('\n') }, resumes: [] },
      has: ['class="body-text clamp-6 pre-wrap"', '… 查看全部'],
      count: [['class="body-text clamp-6 pre-wrap"', 2]],
      lacks: ['收起 ▴'] },
    { page: 'pages/seeker/job-detail.vue', name: '岗位详情：原文不长时全文显示，不出“查看全部”',
      data: { job: { ...job, description: '负责服务端开发', requirements: '熟悉 Java' }, resumes: [] },
      has: ['负责服务端开发', '熟悉 Java'],
      lacks: ['clamp-6', '查看全部'] },
    { page: 'pages/seeker/job-detail.vue', name: '岗位详情：点开“查看全部”后全文显示',
      data: { job: { ...job, description: Array(9).fill('负责服务端接口的设计、开发和维护工作').join('\n') }, descOpen: true, resumes: [] },
      has: ['收起 ▴'],
      lacks: ['clamp-6', '查看全部'] },
    { page: 'pages/seeker/job-detail.vue', name: '投递弹窗：这份简历已经算过匹配，直接给分数和差距',
      data: { job, showApply: true, resumes: [{ id: 2, fileName: 'a.pdf', isDefault: 1 }], resumeId: 2,
              matchResult: { score: 86, gaps: ['Redis'], aiMeta: MODEL_NOTE }, matchResumeId: 2 },
      has: ['AI 匹配度 86 分', '与岗位的差距：Redis', '>确认投递</button>'],
      lacks: ['开始匹配', 'score-rule', '没有发现明显的技能差距'] },
    { page: 'pages/seeker/job-detail.vue', name: '投递弹窗：规则算的匹配分不强调，没有差距时也写明',
      data: { job, showApply: true, resumes: [{ id: 2, fileName: 'a.pdf', isDefault: 1 }], resumeId: 2,
              matchResult: { score: 70, gaps: [], aiMeta: RULE_NOTE }, matchResumeId: 2 },
      has: ['规则匹配度 70 分', 'apply-match score-rule', '没有发现明显的技能差距'] },
    { page: 'pages/seeker/job-detail.vue', name: '投递弹窗：还没算过匹配（或换了简历），提示可以当场算',
      data: { job, showApply: true, resumes: [{ id: 1, fileName: 'a.pdf' }, { id: 2, fileName: 'b.pdf' }], resumeId: 2,
              matchResult: { score: 86, gaps: ['Redis'], aiMeta: MODEL_NOTE }, matchResumeId: 1 },
      has: ['投递前先对照这份简历和岗位，看看差距在哪', '>开始匹配</button>'],
      lacks: ['匹配度 86 分', '与岗位的差距'] },
    { page: 'pages/seeker/job-detail.vue', name: '投递弹窗：从没算过匹配',
      data: { job, showApply: true, resumes: [{ id: 2, fileName: 'a.pdf', isDefault: 1 }], resumeId: 2 },
      has: ['投递前先对照这份简历和岗位，看看差距在哪', '>开始匹配</button>'],
      lacks: ['匹配度', '与岗位的差距'] },

    // ---- 是否推荐投递（匹配分下面的一句结论）、招聘 HR、投递人数、相似岗位 ----
    { page: 'pages/seeker/job-detail.vue', name: '岗位详情：匹配分下面写“推荐投递”（86 分）',
      data: { job, resumes: [], matchResult: { score: 86, summary: '很匹配', highlights: ['Java'], gaps: [], aiMeta: MODEL_NOTE } },
      has: ['advice advice-yes', '>推荐投递</text>', '岗位要求和你的简历比较吻合，可以投'],
      lacks: ['可以一试', '暂不推荐'] },
    { page: 'pages/seeker/job-detail.vue', name: '岗位详情：65 分写“可以一试”',
      data: { job, resumes: [], matchResult: { score: 65, summary: '部分匹配', highlights: [], gaps: ['Redis'], aiMeta: RULE_NOTE } },
      has: ['advice advice-maybe', '>可以一试</text>', '有几项要求还没对上，投递时可以在附言里说明相关经历'],
      lacks: ['推荐投递', '暂不推荐'] },
    { page: 'pages/seeker/job-detail.vue', name: '岗位详情：40 分写“暂不推荐”',
      data: { job, resumes: [], matchResult: { score: 40, summary: '差距较大', highlights: [], gaps: ['Java'], aiMeta: MODEL_NOTE } },
      has: ['advice advice-no', '>暂不推荐</text>', '和岗位要求差距较大，先把简历里的相关经历补上再投'],
      lacks: ['推荐投递', '可以一试'] },
    { page: 'pages/seeker/job-detail.vue', name: '岗位详情：投递弹窗里也有这句结论',
      data: { job, showApply: true, resumes: [{ id: 2, fileName: 'a.pdf', isDefault: 1 }], resumeId: 2,
              matchResult: { score: 90, gaps: [], aiMeta: MODEL_NOTE }, matchResumeId: 2 },
      has: ['advice advice-inline advice-yes', '>推荐投递</text>'] },
    { page: 'pages/seeker/job-detail.vue', name: '岗位详情：还没算匹配分时不显示结论',
      data: { job, resumes: [] },
      lacks: ['推荐投递', '可以一试', '暂不推荐', 'advice'] },
    { page: 'pages/seeker/job-detail.vue', name: '岗位详情：招聘 HR、投递人数、相似岗位',
      data: { job: { ...job, hrName: '张招聘', applicationCount: 12, recentApplicationCount: 3 },
              similar: [
                  { id: 2, title: 'Go 后端', companyName: '云启网络', city: '北京', salaryMin: 15, salaryMax: 25, applicationCount: 4 },
                  { id: 3, title: 'Python 后端', companyName: '深蓝云', city: '上海', salaryMin: 12, salaryMax: 18, applicationCount: 0 }] },
      has: ['📮 12 人投递<text> · 近 7 日 3 人</text>', '招聘 HR · 发布了这个岗位', 'hr-name">张招聘</view>', '为你推荐', '同类别、技能相近的岗位',
            'sim-title">Go 后端</view>', '云启网络<text> · 北京</text><text> · 4 人投递</text>', 'sim-salary">15-25K</text>',
            'sim-title">Python 后端</view>', '深蓝云<text> · 上海</text><text> · 0 人投递</text>'],
      count: [['class="sim-row"', 2]],
      lacks: ['招聘 HR · 发布了这个岗位</view><view class="avatar"'] },
    { page: 'pages/seeker/job-detail.vue', name: '岗位详情：旧数据没有 HR 名和投递人数，也没有相似岗位',
      data: { job, similar: [] },
      lacks: ['招聘 HR', '人投递', '为你推荐'] },

    { page: 'pages/seeker/applications.vue', name: '我的投递：规则分 + 计算中',
      data: { list: [
          { id: 1, status: 'SUBMITTED', jobTitle: 'Java 后端', matchScore: 86, matchSource: 'RULE', createdAt: old },
          { id: 2, status: 'SUBMITTED', jobTitle: '前端', matchScore: null, matchSource: null, createdAt: fresh },
          { id: 3, status: 'WITHDRAWN', jobTitle: '测试', matchScore: null, createdAt: fresh }] },
      has: ['规则匹配度 86 分', 'score-badge score-rule', '匹配分计算中'],
      lacks: ['AI 匹配度', '>匹配度 86 分'],
      count: [['匹配分计算中', 1]] },
    { page: 'pages/seeker/applications.vue', name: '我的投递：大模型分',
      data: { list: [{ id: 1, status: 'SUBMITTED', jobTitle: 'Java 后端', matchScore: 86, matchSource: 'MODEL', createdAt: old }] },
      has: ['AI 匹配度 86 分'],
      lacks: ['规则', '计算中', 'score-rule'] },
    { page: 'pages/seeker/applications.vue', name: '我的投递：旧数据（没有来源）',
      data: { list: [{ id: 1, status: 'OFFER', jobTitle: 'Java 后端', matchScore: 86, matchSource: null, createdAt: old }] },
      has: ['>匹配度 86 分</view>'],
      lacks: ['AI 匹配度', '规则匹配度', '计算中'] },

    { page: 'pages/hr/applications.vue', name: 'HR 投递列表：规则分 + 计算中',
      data: { list: [
          { id: 1, status: 'SUBMITTED', seekerName: '张三', jobTitle: 'Java', matchScore: 70, matchSource: 'RULE', createdAt: old },
          { id: 2, status: 'SUBMITTED', seekerName: '李四', jobTitle: 'Java', matchScore: null, createdAt: fresh }] },
      has: ['score-badge score-rule">规则匹配度 70 分', 'score-badge score-pending">匹配分计算中'],
      lacks: ['AI 匹配度', 'score-badge">'] },
    { page: 'pages/hr/applications.vue', name: 'HR 投递列表：大模型分',
      data: { list: [{ id: 1, status: 'SUBMITTED', seekerName: '张三', jobTitle: 'Java', matchScore: 70, matchSource: 'MODEL', createdAt: old }] },
      has: ['score-badge">AI 匹配度 70 分'],
      lacks: ['规则', '计算中', 'score-rule'] },
    { page: 'pages/hr/applications.vue', name: 'HR 投递列表：旧数据（没有来源）',
      data: { list: [{ id: 1, status: 'SUBMITTED', seekerName: '张三', jobTitle: 'Java', matchScore: 70, matchSource: null, createdAt: old }] },
      has: ['score-badge score-rule">匹配度 70 分'],
      lacks: ['AI 匹配度', '规则匹配度', '计算中'] },

    { page: 'pages/hr/applicant-detail.vue', name: '候选人详情：规则分 + 规则面试题',
      data: { detail: { status: 'SUBMITTED', matchScore: 80, matchSource: 'RULE', matchSummary: '技能匹配 2/3', parsedJson: '{"skills":["Java"],"name":"张三"}' },
              questions: [question('RULE')] },
      has: ['匹配度（本地规则）', 'class="ring"', 'ring-unit">匹配分</view>', '面试题（本地规则）', '>生成面试题</button>'],
      lacks: ['AI 面试题', 'AI 匹配度', 'AI 生成'] },
    { page: 'pages/hr/applicant-detail.vue', name: '候选人详情：匹配分计算中、还没出题',
      data: { detail: { status: 'SUBMITTED', matchScore: null, createdAt: fresh }, questions: [] },
      has: ['匹配分计算中', '>面试题</view>', '基于岗位与简历生成 5 道面试题'],
      lacks: ['AI', '本地规则'] },
    { page: 'pages/hr/applicant-detail.vue', name: '候选人详情：大模型',
      data: { detail: { status: 'SUBMITTED', matchScore: 80, matchSource: 'MODEL', matchSummary: '技能匹配 3/3' },
              questions: [question('MODEL')] },
      has: ['AI 匹配度', 'AI 面试题'],
      lacks: ['本地规则', 'score-rule'] },
    { page: 'pages/hr/applicant-detail.vue', name: '候选人详情：旧数据（没有来源）',
      data: { detail: { status: 'SUBMITTED', matchScore: 80, matchSource: null, createdAt: old }, questions: [] },
      has: ['>匹配度</view>', '>面试题</view>'],
      lacks: ['AI', '本地规则'] },

    { page: 'pages/seeker/resume.vue', name: '简历：规则解析',
      data: { resumes: [{ id: 1, fileName: 'a.pdf', fileType: 'pdf', status: 'PARSED', parseSource: 'RULE', isDefault: 1, createdAt: old, parsedJson: '{"skills":["Java"],"name":"张三"}' }] },
      has: ['tag tag-dot tag-green">已解析</text>', 'tag tag-gray">规则</text>', '由本地规则解析，未使用大模型', '上传后自动解析技能与经历'],
      // 标签里的文字紧贴着标签，前后不多出空格
      lacks: ['>已解析 <', '> 已解析', '>AI</text>', '> 规则'] },
    { page: 'pages/seeker/resume.vue', name: '简历：大模型解析',
      data: { resumes: [{ id: 1, fileName: 'a.pdf', fileType: 'pdf', status: 'PARSED', parseSource: 'MODEL', isDefault: 1, createdAt: old, parsedJson: '{"skills":["Java"]}' }] },
      has: ['tag tag-green">AI</text>'],
      lacks: ['由本地规则解析', '>规则</text>'] },
    { page: 'pages/seeker/resume.vue', name: '简历：旧数据（没有来源）',
      data: { resumes: [{ id: 1, fileName: 'a.pdf', fileType: 'pdf', status: 'PARSED', parseSource: null, isDefault: 1, createdAt: old, parsedJson: '{"skills":["Java"]}' }] },
      has: ['tag tag-dot tag-green">已解析</text>'],
      lacks: ['>AI</text>', '>规则</text>', '> 规则', '由本地规则解析'] },
    { page: 'pages/seeker/resume.vue', name: '简历：每份简历都有“查看全文”按钮，没点开时没有弹窗',
      data: { resumes: [{ id: 1, fileName: '简历.pdf', fileType: 'pdf', status: 'PARSED', parseSource: null, isDefault: 1, createdAt: old, rawText: '原文', parsedJson: '{"skills":["Java"]}' }] },
      has: ['>查看全文</button>'],
      count: [['>查看全文</button>', 1]],
      lacks: ['简历全文', '复制全文'] },
    { page: 'pages/seeker/resume.vue', name: '简历：查看全文弹窗',
      data: { resumes: [], full: { id: 1, fileName: '张三-简历.pdf', fileType: 'pdf', createdAt: old, rawText: '张三\n男，1998 年生\n熟悉 Java、MySQL' } },
      has: ['dlg-title">简历全文</text>', '张三-简历.pdf', '26 字 · 上传于 2026-12-01 09:00', '张三 男，1998 年生 熟悉 Java、MySQL', '>复制全文</button>', '>关闭</button>'] },

    { page: 'pages/hr/interview-detail.vue', name: '面试详情：规则面试题 + 规则评价',
      data: { detail: { status: 'COMPLETED', applicationId: 1 },
              questions: [question('RULE')],
              evaluation: { overallScore: 78, suggestion: '建议录用', summary: '基础扎实', dimensions: { 专业能力: 80, 沟通表达: 75 }, source: 'RULE', createdAt: old } },
      has: ['面试题（本地规则）', '面试评价（本地规则）', '>生成面试题</button>', '>生成面试评价</button>', '面试已完成，可以在下方生成面试评价'],
      lacks: ['AI'] },
    { page: 'pages/hr/interview-detail.vue', name: '面试详情：大模型',
      data: { detail: { status: 'COMPLETED', applicationId: 1 },
              questions: [question('MODEL')],
              evaluation: { overallScore: 78, suggestion: '建议录用', summary: '基础扎实', dimensions: { 专业能力: 80 }, source: 'MODEL' } },
      has: ['AI 面试题', 'AI 面试评价'],
      lacks: ['本地规则'] },
    { page: 'pages/hr/interview-detail.vue', name: '面试详情：还没有题和评价',
      data: { detail: { status: 'SCHEDULED', applicationId: 1 }, questions: [], evaluation: null },
      has: ['>面试题</view>', '>面试评价</view>'],
      lacks: ['AI', '本地规则'] },

    // ---- 文字面试（第 8 步）----
    { page: 'pages/seeker/applications.vue', name: '我的投递：文字面试进度',
      data: { list: [
          { id: 1, status: 'SUBMITTED', jobTitle: 'Java 后端', createdAt: old },
          { id: 2, status: 'VIEWED', jobTitle: '前端', createdAt: old },
          { id: 3, status: 'INTERVIEWING', jobTitle: '测试', createdAt: old },
          { id: 4, status: 'INTERVIEWING', jobTitle: '运维', createdAt: old },
          { id: 5, status: 'OFFER', jobTitle: '实施', createdAt: old }],
        chats: { 1: { status: 'ACTIVE', source: 'MODEL', current: 2, questionCount: 5 },
                 2: { status: 'FINISHED', source: 'RULE', current: 5, questionCount: 5 },
                 3: { status: 'FINISHED', source: 'MODEL', current: 3, questionCount: 5 } } },
      has: ['AI 文字面试 · 进行中，第 2 / 5 题', '文字面试（本地规则） · 已结束，作答到第 5 / 5 题', 'AI 文字面试 · 已结束，作答到第 3 / 5 题'],
      count: [['>开始面试</button>', 1], ['>继续面试</button>', 1], ['>查看面试记录</button>', 2], ['未开始', 1], ['>撤回投递</button>', 4]] },
    { page: 'pages/seeker/applications.vue', name: '我的投递：接口还没返回面试进度',
      data: { list: [{ id: 1, status: 'SUBMITTED', jobTitle: 'Java 后端', createdAt: old }], chats: {} },
      has: ['>开始面试</button>', '未开始'],
      lacks: ['AI', '本地规则'] },

    { page: 'pages/seeker/ai-interview.vue', name: '文字面试页：进行中（大模型主持，正在等回复）',
      data: { id: 7, application: { jobTitle: 'Java 后端', companyName: '某某科技' }, typing: true, draft: ' 我用过 Redis ',
        chat: { status: 'ACTIVE', sessionNo: 1, current: 2, questionCount: 5, probes: 1, turns: 2, source: 'MODEL', messages: [
          { id: 1, role: 'INTERVIEWER', action: 'ask', questionNo: 1, content: '第一个问题', source: null },
          { id: 2, role: 'CANDIDATE', action: null, questionNo: 1, content: '我的回答', source: null },
          { id: 3, role: 'INTERVIEWER', action: 'probe', questionNo: 2, content: '追问一下', source: 'MODEL' }] } },
      has: ['chat-progress">AI 文字面试：第 2 / 5 题，已追问 1 次</view>', '>进行中</text>', '某某科技', 'msg-ai', 'msg-mine', '第 1 题', '第 2 题 · 追问', '我的回答',
            '面试官正在思考…', '>结束面试</button>', '>发送</button>', 'chat-field'],
      count: [['bubble-meta', 2]],
      lacks: ['本地规则', '重新面试', '正在准备面试题', 'AI 生成'] },
    { page: 'pages/seeker/ai-interview.vue', name: '文字面试页：已结束（本地规则主持）',
      data: { id: 7, application: { jobTitle: 'Java 后端', companyName: '某某科技' },
        chat: { status: 'FINISHED', sessionNo: 2, current: 5, questionCount: 5, probes: 0, turns: 5, source: 'RULE', messages: [
          { id: 9, role: 'INTERVIEWER', action: 'ask', questionNo: 1, content: '第一个问题', source: null },
          { id: 10, role: 'CANDIDATE', action: null, questionNo: 1, content: '我的回答', source: null },
          { id: 11, role: 'INTERVIEWER', action: 'wrap_up', questionNo: 5, content: '今天的面试就到这里', source: 'RULE' },
          { id: 12, role: 'SYSTEM', action: 'finish', questionNo: 5, content: '候选人主动结束了面试', source: null }] } },
      has: ['chat-progress">文字面试（本地规则）：作答到第 5 / 5 题，共发言 5 次</view>', '>已结束</text>', '>重新面试</button>', '本轮面试已结束', '候选人主动结束了面试',
        // 模板话术的气泡上标“规则”
        '>结束<text class="src-tag">规则</text>'],
      count: [['候选人主动结束了面试', 1], ['class="chat-avatar chat-avatar-rule"', 2], ['src-tag', 1]],
      lacks: ['AI 文字面试', 'AI 面试官', '追问', '>结束面试</button>', '面试官正在思考', '>发送</button>', '正在准备面试题'] },
    { page: 'pages/seeker/ai-interview.vue', name: '文字面试页：刚开始，面试官在想开场白（边生成边显示）',
      data: { id: 7, starting: true, typing: true, partial: '你好，我是', chat: null, application: { jobTitle: 'Java 后端' } },
      has: ['面试官正在准备开场白…', 'Java 后端', 'pre-wrap">你好，我是</text><text class="caret"></text>', 'id="typing"'],
      lacks: ['AI', '本地规则', '>发送</button>', '>结束面试</button>', '重新面试', '重试', '正在准备面试题'] },
    { page: 'pages/seeker/ai-interview.vue', name: '文字面试页：开场白还没开口时是三个跳动的点',
      data: { id: 7, starting: true, typing: true, partial: '', chat: null, application: {} },
      has: ['面试官正在准备开场白…', '面试官正在思考…', 'typing-dot'], lacks: ['正在准备面试题'] },
    { page: 'pages/seeker/ai-interview.vue', name: '文字面试页：面试记录还没返回',
      data: { id: 7, loading: true, chat: null, application: {} },
      has: ['正在加载面试记录…', 'chat-progress">正在加载面试记录…</view>'],
      lacks: ['AI', '本地规则', '正在准备面试题', '正在准备开场白', '重试'] },
    { page: 'pages/seeker/ai-interview.vue', name: '文字面试页：记录没加载出来或开场白没生成出来时给出重试',
      data: { id: 7, loadError: '开场白没能生成出来，请重试', chat: null, application: {} },
      has: ['面试没能开始', '开场白没能生成出来，请重试', 'chat-progress">面试还没开始</view>', '>重试</button>'],
      lacks: ['AI', '本地规则', '正在准备面试题', '正在准备开场白', '正在加载', '>发送</button>', '重新面试', '面试官正在思考'] },
    { page: 'pages/seeker/ai-interview.vue', name: '文字面试页：大模型写的气泡不标“规则”，追问的那句带“第 2 题 · 追问”',
      data: { id: 7, application: { jobTitle: 'Java 后端', companyName: '某某科技' },
        chat: { status: 'ACTIVE', sessionNo: 1, current: 2, questionCount: 5, probes: 1, turns: 1, source: 'MODEL', messages: [
          { id: 1, role: 'INTERVIEWER', action: 'ask', questionNo: 1, content: '开场白', source: 'MODEL' },
          { id: 2, role: 'CANDIDATE', action: null, questionNo: 1, content: '我的回答', source: null },
          { id: 3, role: 'INTERVIEWER', action: 'probe', questionNo: 2, content: '追问一下', source: 'MODEL' }] } },
      has: ['第 1 题</view>', '第 2 题 · 追问</view>'], count: [['src-tag', 0]] },
    { page: 'pages/seeker/ai-interview.vue', name: '文字面试页：本地规则主持时头像用灰色，已有记录再刷新不显示“正在加载”',
      data: { id: 7, loading: true, application: { jobTitle: 'Java 后端', companyName: '某某科技' },
        chat: { status: 'ACTIVE', sessionNo: 1, current: 1, questionCount: 3, source: 'RULE', messages: [
          { id: 1, role: 'INTERVIEWER', action: 'ask', questionNo: 1, content: '第一个问题', source: null }] } },
      has: ['chat-avatar-rule', 'chat-progress">文字面试（本地规则）：第 1 / 3 题</view>'],
      count: [['class="chat-avatar chat-avatar-rule"', 1], ['class="done q-dot"', 0]],
      lacks: ['正在加载面试记录', 'AI'] },

    // ---- 回答先发出、面试官的话边生成边显示、完成面试 ----
    { page: 'pages/seeker/ai-interview.vue', name: '文字面试页：点发送后回答先出现在右边，面试官还在想',
      data: { id: 7, application: { jobTitle: 'Java 后端', companyName: '某某科技' }, typing: true, draft: '',
        pending: [{ id: 'p1', content: '我给关键字段加了联合索引' }],
        chat: { status: 'ACTIVE', sessionNo: 1, current: 2, questionCount: 5, source: 'MODEL', messages: [
          { id: 3, role: 'INTERVIEWER', action: 'ask', questionNo: 2, content: '第二个问题', source: null }] } },
      has: ['class="msg msg-mine"', '我给关键字段加了联合索引', '面试官正在思考…', 'typing-dot', 'chat-field'],
      count: [['class="msg msg-mine"', 1], ['class="msg msg-ai"', 2], ['id="pp1"', 1]],
      lacks: ['caret', '完成面试'] },
    { page: 'pages/seeker/ai-interview.vue', name: '文字面试页：面试官开口后边生成边显示（带光标），不再写“正在思考”',
      data: { id: 7, application: { jobTitle: 'Java 后端', companyName: '某某科技' }, typing: true, partial: '你提到加了索引，能说说',
        chat: { status: 'ACTIVE', sessionNo: 1, current: 2, questionCount: 5, source: 'MODEL', messages: [
          { id: 3, role: 'INTERVIEWER', action: 'ask', questionNo: 2, content: '第二个问题', source: null }] } },
      has: ['你提到加了索引，能说说</text><text class="caret"></text>'],
      lacks: ['面试官正在思考', 'typing-dot'] },
    { page: 'pages/seeker/ai-interview.vue', name: '文字面试页：回复落库后最后一句话接着逐字放出来',
      data: { id: 7, application: { jobTitle: 'Java 后端', companyName: '某某科技' }, reveal: 5,
        chat: { status: 'ACTIVE', sessionNo: 1, current: 2, questionCount: 5, source: 'MODEL', messages: [
          { id: 4, role: 'CANDIDATE', action: null, questionNo: 2, content: '我的回答', source: null },
          { id: 5, role: 'INTERVIEWER', action: 'probe', questionNo: 2, content: '你提到加了索引，为什么选联合索引？', source: 'MODEL' }] } },
      has: ['pre-wrap">你提到加了</text><text class="caret"></text>', '我的回答'],
      // 只有最后一句话在逐字显示，前面的回答是完整的，也不带光标
      count: [['class="caret"', 1]],
      lacks: ['你提到加了索引，为什么'] },
    { page: 'pages/seeker/ai-interview.vue', name: '文字面试页：面试已结束、还没点“完成面试”',
      data: { id: 7, application: { jobTitle: 'Java 后端', companyName: '某某科技' },
        chat: { status: 'FINISHED', sessionNo: 1, current: 5, questionCount: 5, turns: 5, source: 'MODEL', applicationStatus: 'VIEWED', messages: [
          { id: 11, role: 'INTERVIEWER', action: 'wrap_up', questionNo: 5, content: '今天的面试就到这里', source: 'MODEL' }] } },
      has: ['>完成面试</button>', '>重新面试</button>', '本轮面试已结束', '点下面的「完成面试」，这条投递的进度会更新为「面试中」。'],
      lacks: ['面试已完成', '查看我的投递'] },
    { page: 'pages/seeker/ai-interview.vue', name: '文字面试页：点过“完成面试”后（投递已是面试中）',
      data: { id: 7, application: { jobTitle: 'Java 后端', companyName: '某某科技' },
        chat: { status: 'FINISHED', sessionNo: 1, current: 5, questionCount: 5, turns: 5, source: 'MODEL', applicationStatus: 'INTERVIEWING', messages: [
          { id: 11, role: 'INTERVIEWER', action: 'wrap_up', questionNo: 5, content: '今天的面试就到这里', source: 'MODEL' }] } },
      has: ['>查看我的投递</button>', '面试已完成', '你的投递进度已更新为「面试中」', 'finish-note-done'],
      lacks: ['>完成面试</button>', '本轮面试已结束'] },
    { page: 'pages/seeker/ai-interview.vue', name: '文字面试页：面试进行中不出现“完成面试”',
      data: { id: 7, application: { jobTitle: 'Java 后端', companyName: '某某科技' },
        chat: { status: 'ACTIVE', sessionNo: 1, current: 2, questionCount: 5, source: 'MODEL', applicationStatus: 'SUBMITTED', messages: [
          { id: 3, role: 'INTERVIEWER', action: 'ask', questionNo: 2, content: '第二个问题', source: null }] } },
      has: ['>发送</button>'],
      lacks: ['完成面试', 'finish-note'] },

    // ---- 消息弹窗、求职者档案页 ----
    { page: 'pages/common/messages.vue', name: '消息通知：没点开时没有弹窗',
      data: { list: [{ id: 1, title: '投递状态更新', content: '您的投递已进入面试。', type: 'APPLICATION', isRead: 0, createdAt: old }] },
      has: ['投递状态更新'],
      lacks: ['消息详情'] },
    { page: 'pages/common/messages.vue', name: '消息通知：点开一条消息弹出全文，可以翻到下一条',
      data: { list: [
          { id: 1, title: '投递状态更新', content: '您的投递已进入面试。\n请留意 HR 的联系。', type: 'APPLICATION', isRead: 1, createdAt: old },
          { id: 2, title: '面试邀请', content: '已安排线上面试，时间：2026-12-28 14:00。', type: 'INTERVIEW', isRead: 0, createdAt: old }],
        current: { id: 1, title: '投递状态更新', content: '您的投递已进入面试。\n请留意 HR 的联系。', type: 'APPLICATION', isRead: 1, createdAt: old } },
      has: ['dlg-title">消息详情</text>', 'msg-dialog-title">投递状态更新</view>', '您的投递已进入面试。 请留意 HR 的联系。', 'class="tag tag-gray">投递</text>', '2026-12-01 09:00 · 2026-12-01',
            'class="btn btn-ghost" disabled>上一条</button>', 'class="btn">下一条</button>'] },
    { page: 'pages/common/messages.vue', name: '消息通知：翻到最后一条时按钮变成“知道了”',
      data: { list: [{ id: 1, title: '录用通知', content: '恭喜！', type: 'SYSTEM', isRead: 1, createdAt: old }],
        current: { id: 1, title: '录用通知', content: '恭喜！', type: 'SYSTEM', isRead: 1, createdAt: old } },
      has: ['class="btn">知道了</button>', 'class="btn btn-ghost" disabled>上一条</button>'],
      lacks: ['下一条'] },

    { page: 'pages/seeker/profile.vue', name: '求职者档案：主界面只读，四个入口横向卡片，手机邮箱带复制按钮',
      data: { user: { nickname: 'wangxm', username: 'seeker01', role: 'SEEKER', phone: '13812345678', email: 'wangxm@example.com' },
        profile: { realName: '王小明', gender: '男', city: '杭州', education: '本科', school: '浙江大学', major: '软件工程', workYears: 2, skills: 'Java,MySQL', selfIntro: '两年后端经验' } },
      has: ['p-name">王小明</view>', 'pc-text">13812345678</text><text class="pc-copy">复制</text>', 'pc-text">wangxm@example.com</text><text class="pc-copy">复制</text>',
            '我的简历', '我的投递', '我的面试', '消息通知', '求职者档案', '>编辑资料 ›</text>', 'info-v">本科</view>', 'info-v">浙江大学</view>', 'info-v">软件工程</view>', 'info-v">2 年</view>',
            '>Java</text>', '>MySQL</text>', '两年后端经验'],
      count: [['class="pc-copy"', 2], ['class="quick-card"', 4]],
      // 主界面上没有档案的输入框（修改密码那两张输入框除外），改资料走“编辑资料”弹窗
      lacks: ['<input class="input"', '<textarea class="textarea"', '保存档案'] },
    { page: 'pages/seeker/profile.vue', name: '求职者档案：没填手机时不显示复制按钮',
      data: { user: { username: 'seeker01', role: 'SEEKER', phone: '', email: '' }, profile: {} },
      has: ['未填写手机', '未填写邮箱'],
      count: [['class="pc-copy"', 0]] },
    { page: 'pages/seeker/profile.vue', name: '求职者档案：四张入口卡片上的数量',
      data: { user: { username: 'seeker01', role: 'SEEKER' }, profile: {}, counts: { resume: 2, applications: 5, interviews: 1, unread: 3 } },
      has: ['2 份简历', '5 条投递', '1 场面试', '3 条未读'] },
    { page: 'pages/seeker/profile.vue', name: '求职者档案：没填的项写“未填写”，档案缺得多的提醒去上传简历',
      data: { user: { username: 'seeker01', role: 'SEEKER' }, profile: { realName: '王小明', workYears: 0 } },
      has: ['>未填写</view>', '还没有写自我介绍', '上传简历，自动填入档案'],
      lacks: ['用已上传的简历补全', '0 年'] },
    { page: 'pages/seeker/profile.vue', name: '求职者档案：有解析过的简历时可以直接补全',
      data: { user: { username: 'seeker01', role: 'SEEKER' }, profile: { realName: '王小明' },
        resumes: [{ id: 1, status: 'PARSED', isDefault: 1, parsedJson: '{"school":"浙江大学"}' }] },
      has: ['档案里还有 6 项没填（城市、学历、院校、专业、技能、自我介绍）', '用已上传的简历补全'] },
    { page: 'pages/seeker/profile.vue', name: '求职者档案：编辑资料弹窗（手机、邮箱也在里面改）',
      data: { user: { nickname: 'wangxm', username: 'seeker01', role: 'SEEKER', phone: '13812345678', email: 'wangxm@example.com' }, profile: {}, editing: true,
        form: { realName: '王小明', gender: '男', city: '杭州', education: '本科', school: '浙江大学', major: '软件工程', workYears: '2', skills: 'Java,MySQL', selfIntro: '两年后端经验', phone: '13812345678', email: 'wangxm@example.com' } },
      has: ['dlg-title">编辑资料</text>', '>账号信息</view>', '>手机号</view>', 'value="13812345678"', '>邮箱</view>', 'value="wangxm@example.com"',
            '手机和邮箱留空表示不修改', '真实姓名', 'input picker">本科<text class="picker-caret">▾</text>', 'value="Java,MySQL"', '>保存</button>', '>取消</button>'] },
    { page: 'pages/seeker/profile.vue', name: '求职者档案：没点“编辑资料”时没有弹窗',
      data: { user: { username: 'seeker01', role: 'SEEKER' }, profile: {} },
      lacks: ['编辑资料</text>', '>保存</button>'] },

    // ---- 管理员：三张卡片点进去的列表 ----
    { page: 'pages/admin/home.vue', name: '管理员首页：六张统计卡片都能点，投递 / 面试 / 人才库三张写明有明细',
      data: { stats: { seekerCount: 72, hrCount: 6, companyCount: 6, totalJobs: 421, publishedJobs: 352 }, shown: { totalUsers: 79, companyCount: 6, totalJobs: 421, totalApplications: 144, totalInterviews: 34, totalTalents: 1 } },
      count: [['class="stat-card stat-click"', 6], ['明细 ›', 3]] },
    { page: 'pages/admin/applications.vue', name: '平台投递：候选人、状态、匹配分',
      data: { list: [
          { id: 5, jobTitle: 'Java 后端', companyName: '星辰科技', jobCity: '杭州', status: 'INTERVIEWING', seekerName: 'wangxm', realName: '王小明', matchScore: 86, createdAt: old },
          { id: 6, jobTitle: '前端', companyName: null, jobCity: null, status: 'SUBMITTED', seekerName: 'liuyx', realName: 'liuyx', matchScore: null, createdAt: old }] },
      has: ['候选人：王小明（wangxm）', '星辰科技<text> · 杭州</text>', '匹配分：86 分', 'tag tag-dot tag-orange">面试中</text>',
            '候选人：liuyx', '>—</text>', '匹配分：还没有算出来', 'tag tag-dot">已投递</text>', '投递于 2026-12-01 09:00'] },
    { page: 'pages/admin/applications.vue', name: '平台投递：筛选后没有结果',
      data: { status: 'WITHDRAWN', list: [] },
      has: ['没有找到匹配的投递', '>看全部</button>'] },
    { page: 'pages/admin/applications.vue', name: '平台投递：还没有投递',
      data: { list: [] },
      has: ['还没有投递'],
      lacks: ['看全部'] },
    { page: 'pages/admin/interviews.vue', name: '平台面试：候选人、企业、HR、时间、方式',
      data: { list: [
          { id: 701, jobTitle: 'Java 后端', companyName: '星辰科技', hrName: '张招聘', status: 'SCHEDULED', interviewTime: inDays(1, 14, 0), type: 'ONLINE', location: '腾讯会议 123', seekerName: 'wangxm', realName: '王小明' },
          { id: 702, jobTitle: '算法', companyName: '深蓝云', hrName: '李敏', status: 'COMPLETED', interviewTime: '2026-12-20T10:00:00', type: 'OFFLINE', location: '上海市浦东新区', seekerName: '陈志远', realName: '陈志远' }] },
      has: ['候选人：王小明（wangxm）', '星辰科技<text> · HR 张招聘</text>', 'rec-sub">明天 14:00 ·', '<text class="rec-ico">💻</text>', '线上面试<text> · 腾讯会议 123</text>', 'tag tag-dot tag-orange">已预约</text>',
            '候选人：陈志远', '深蓝云<text> · HR 李敏</text>', '线下面试<text> · 上海市浦东新区</text>', 'tag tag-dot tag-green">已完成</text>'] },
    { page: 'pages/admin/interviews.vue', name: '平台面试：还没有面试',
      data: { list: [] },
      has: ['还没有面试', 'HR 为候选人预约面试后'] },
    { page: 'pages/admin/talents.vue', name: '人才库：候选人、技能、标签、被谁收藏',
      data: { list: [
          { id: 1, seekerName: '王小明', realName: '王小明', education: '本科', school: '浙江大学', seekerSkills: 'Java,MySQL', tags: 'Java,后端', note: '基础扎实', companyName: '星辰科技', hrName: '张招聘', createdAt: old },
          { id: 2, seekerName: '周子墨', realName: '周子墨', education: null, school: null, seekerSkills: '', tags: '', note: '', companyName: null, hrName: null, createdAt: old }] },
      has: ['rec-title">王小明</view>', '本科 · 浙江大学', '>Java</text>', '>MySQL</text>', 'Java,后端', '基础扎实', '星辰科技 · HR 张招聘 收藏',
            'rec-title">周子墨</view>', '档案里还没填学校和学历', '未关联企业 · HR — 收藏'] },

    { page: 'pages/hr/applicant-detail.vue', name: '候选人详情：没有文字面试记录',
      data: { detail: { status: 'SUBMITTED', matchScore: 80, matchSource: 'RULE' }, questions: [], chat: { status: 'NONE', source: null, messages: [] } },
      has: ['>文字面试记录</view>', '候选人还没有进行文字面试'],
      lacks: ['>展开</button>', 'AI', '模板话术'] },
    { page: 'pages/hr/applicant-detail.vue', name: '候选人详情：AI 文字面试记录（展开，其中一句是模板话术）',
      data: { detail: { status: 'INTERVIEWING', matchScore: 80, matchSource: 'MODEL' }, questions: [], showChat: true,
        chat: { status: 'FINISHED', sessionNo: 1, current: 5, questionCount: 5, turns: 2, source: 'MODEL', messages: [
          { id: 1, role: 'INTERVIEWER', action: 'ask', questionNo: 1, content: '请自我介绍', source: null },
          { id: 2, role: 'CANDIDATE', action: null, questionNo: 1, content: '我叫张三', source: null },
          { id: 3, role: 'INTERVIEWER', action: 'probe', questionNo: 1, content: '说说你负责的模块', source: 'MODEL' },
          { id: 4, role: 'CANDIDATE', action: null, questionNo: 1, content: '订单模块', source: null },
          { id: 5, role: 'INTERVIEWER', action: 'move_on', questionNo: 2, content: '下一个问题', source: 'RULE' }] } },
      has: ['AI 文字面试记录</view>', '>收起</button>', 'AI 文字面试 · 已结束，作答到第 5 / 5 题，共发言 2 次（第 1 轮）',
            '面试官', '候选人', '第 1 题 · 追问', '第 2 题', '模板话术', '我叫张三'],
      count: [['模板话术', 1]],
      lacks: ['本地规则', '候选人还没有进行'] },

    { page: 'pages/hr/interview-detail.vue', name: '面试详情：候选人做过 AI 文字面试，可直接生成评价',
      data: { detail: { status: 'COMPLETED', applicationId: 1 }, questions: [], evaluation: null,
        transcript: { status: 'FINISHED', sessionNo: 1, current: 5, questionCount: 5, turns: 5, source: 'MODEL', text: 'AI 文字面试记录（第 1 轮）：共 5 题。\n问：请自我介绍。\n答：我叫张三。' } },
      has: ['>填入文字面试记录</button>', 'AI 文字面试：第 1 轮，作答到第 5 / 5 题。文本框留空会直接用它生成评价，也可以填入后修改', '>生成面试评价</button>'],
      lacks: ['候选人还没有进行', 'AI 文字面试记录（第'] },
    { page: 'pages/hr/interview-detail.vue', name: '面试详情：候选人没做过文字面试',
      data: { detail: { status: 'COMPLETED', applicationId: 1 }, questions: [], evaluation: null, transcript: { status: 'NONE', text: null } },
      has: ['候选人还没有进行文字面试，请粘贴问答记录', '>生成面试评价</button>'],
      lacks: ['填入文字面试记录', 'AI'] },

    // ---- 评价依据（第 9 步）----
    { page: 'pages/hr/interview-detail.vue', name: '面试详情：评价带逐题依据（大模型）',
      data: { detail: { status: 'COMPLETED', applicationId: 1 }, questions: [],
        evaluation: { overallScore: 61, suggestion: '不建议录用', summary: '不错', source: 'MODEL', createdAt: old,
          dimensions: { 专业技能: 60, 沟通表达: 80 },
          reasons: { 专业技能: '第 1 题讲清了取舍', 沟通表达: '条理清楚', 逻辑思维: '', 岗位匹配: '缺少测试经验' },
          evidence: [
            { index: 1, relevance: 'on_topic', flags: [], comment: '讲清了 RDB 与 AOF 的取舍' },
            { index: 2, relevance: 'partial', flags: ['refusal'], comment: '只说了思路' },
            { index: 3, relevance: 'off_topic', flags: ['injection', 'keyword_dump'], comment: '夹带指令，只罗列术语' }] } },
      has: ['逐条核对', '>第 1 条回答</text>', 'tag tag-green">对题</text>', 'tag tag-orange">部分对题</text>', 'tag tag-gray">表示不会</text>',
            'tag tag-red">答非所问</text>', 'tag tag-gray">夹带指令</text>', 'tag tag-gray">堆砌术语</text>',
            '讲清了 RDB 与 AOF 的取舍', '只说了思路', '>专业技能：第 1 题讲清了取舍</view>', '>岗位匹配：缺少测试经验</view>',
            '总分 = 专业技能 × 35% + 岗位匹配 × 25% + 逻辑思维 × 25% + 沟通表达 × 15%',
            ADVISORY],
      count: [['条回答</text>', 3]],
      lacks: ['逻辑思维：', '本地规则给的'] },
    { page: 'pages/hr/interview-detail.vue', name: '面试详情：评价带逐题依据（本地规则）',
      data: { detail: { status: 'COMPLETED', applicationId: 1 }, questions: [],
        evaluation: { overallScore: 44, suggestion: '不建议录用', summary: '（本地规则评估）共 1 题', source: 'RULE',
          dimensions: { 专业技能: 40 }, reasons: { 专业技能: '1 题里对题 0 题、部分对题 0 题、没有有效作答 1 题' },
          evidence: [{ index: 1, relevance: 'off_topic', flags: ['injection', 'short'], comment: '回答里夹带了指使评分者的语句，不执行' }] } },
      has: ['面试评价（本地规则）', '逐条核对', 'tag tag-red">答非所问</text>', 'tag tag-gray">夹带指令</text>', 'tag tag-gray">偏短</text>',
            '这是本地规则给的：只比较回答与题目、参考答案的用词重合度', ADVISORY],
      lacks: ['>对题</text>', 'tag-orange', 'tag-gray">表示不会'] },
    { page: 'pages/hr/interview-detail.vue', name: '面试详情：这次升级之前生成的评价没有依据',
      data: { detail: { status: 'COMPLETED', applicationId: 1 }, questions: [],
        evaluation: { overallScore: 78, suggestion: '建议录用', summary: '基础扎实', dimensions: { 专业能力: 80 }, source: 'MODEL' } },
      has: ['基础扎实', ADVISORY],
      lacks: ['逐条核对', '总分 ='] },

    // ---- 面试复核：另一个智能体核对这份评价，只提建议、不改分 ----
    { page: 'pages/hr/interview-detail.vue', name: '面试详情：复核入口（HR 点了才跑）',
      data: { detail: INTERVIEW, questions: [], evaluation: EVALUATION },
      has: ['>面试复核</view>', '>复核这份评价</button>', '对照这份评价和问答记录、候选人简历，看有没有对不上的地方。只是给 HR 的建议，不改分数、不落库。'],
      lacks: ['处建议核对', 'review-issue', 'review-summary', '复核员正在核对'] },
    { page: 'pages/hr/interview-detail.vue', name: '面试详情：复核结果——两处建议核对，每条有类型、两处原文和一句建议；标题写模型名',
      data: { detail: INTERVIEW, questions: [], evaluation: EVALUATION, review: { verdict: 'check', dropped: 1, summary: '评价与简历有出入，建议核实。',
        aiMeta: { source: 'MODEL', model: 'glm-5.2' },
        issues: [
          { type: 'resume_conflict', severity: 'high', where: '第 1 题', quote: '我们项目里用了 Redis 集群', against: '简历：不会 Redis', advice: '请核实 Redis 经验' },
          { type: 'whatever', severity: 'low', where: '总评', quote: '回答具体', against: '只罗列了术语', advice: '把点评改成“回答简略”' }] } },
      has: ['AI 复核 · glm-5.2', 'tag-orange">有 2 处建议核对</text>', '评价与简历有出入，建议核实。',
        'tag tag-red">重点</text>', '>简历与回答矛盾</text>', '>第 1 题</text>',
        '>原文</text><text class="flex1">我们项目里用了 Redis 集群</text>', '>对照</text><text class="flex1">简历：不会 Redis</text>', '>请核实 Redis 经验</view>',
        'tag tag-gray">提示</text>', '>需要核对</text>', '>把点评改成“回答简略”</view>',
        '另有 1 条意见引用的原文在记录里找不到，没有显示'],
      count: [['review-issue"', 2]] },
    { page: 'pages/hr/interview-detail.vue', name: '面试详情：复核没发现问题',
      data: { detail: INTERVIEW, questions: [], evaluation: EVALUATION, reviewing: false,
        review: { verdict: 'ok', issues: [], dropped: 0, summary: '评价与记录一致。', aiMeta: MODEL_NOTE } },
      has: ['tag tag-green">没有发现问题</text>', '评价与记录一致。', 'AI 复核 · deepseek-chat'], lacks: ['review-issue', '另有'] },
    { page: 'pages/hr/interview-detail.vue', name: '面试详情：复核进行中',
      data: { detail: INTERVIEW, questions: [], evaluation: EVALUATION, reviewing: true, review: null },
      has: ['>复核员正在核对…</button>'], lacks: ['>复核这份评价</button>'] },
    { page: 'pages/hr/interview-detail.vue', name: '面试详情：没有大模型时复核用不了，如实说明',
      data: { detail: INTERVIEW, questions: [], evaluation: EVALUATION,
        review: { verdict: 'unavailable', issues: [], dropped: 0, summary: '复核需要大模型，现在用不了：请人工核对评价和问答记录。', aiMeta: RULE_NOTE } },
      has: ['tag tag-gray">现在复核不了</text>', '复核需要大模型，现在用不了：请人工核对评价和问答记录。', '复核（本地规则）', '未配置大模型，以下内容由本地规则计算'] },
    { page: 'pages/hr/interview-detail.vue', name: '面试详情：还没有评价时没有复核入口',
      data: { detail: INTERVIEW, questions: [], evaluation: null }, lacks: ['面试复核', '复核这份评价'] },

    { page: 'pages/hr/talent-pool.vue', name: '人才库：只有标签和备注，不再有 AI 人才分析',
      data: { list: [{ id: 1, realName: '张三', createdAt: old, seekerSkills: 'Java', tags: '后端,3年', note: '基础扎实' }] },
      has: ['张三', '后端', '>编辑备注</button>', '>移除</button>', '备注：基础扎实'],
      // 学历、学校、城市、经验没填的项不显示，不写一串“-”
      lacks: ['- · -', '0 年经验', '人才分析', '潜力', '>AI', '本地规则', 'analysis-box'] },
    { page: 'pages/hr/talent-pool.vue', name: '人才库：资料齐全时写学历、学校、城市和经验',
      data: { list: [{ id: 1, realName: '张三', createdAt: old, seekerSkills: 'Java', education: '本科', school: '某某大学', city: '杭州', workYears: 3 }] },
      has: ['本科 · 某某大学 · 杭州 · 3 年经验'] },

    // ---- 智能体协作记录（第 14 步）----
    { page: 'pages/hr/applicant-detail.vue', name: '候选人详情：智能体协作记录（五步，其中一步有一部分降级成了规则）',
      data: { detail: { status: 'INTERVIEWING', matchScore: 95, matchSource: 'MODEL' }, questions: [], trace: { applicationId: 12, steps: [
          { purpose: 'PARSE_RESUME', name: '简历解析', does: '读简历原文，整理成只有事实的候选人档案', handsTo: '档案交给 人岗匹配、面试出题、AI 面试官',
            output: '从简历原文里解析出 7 项技能：Java、MySQL、Redis、Spring Boot、Vue、K8s 等', runs: 1, source: 'MODEL', model: 'glm-5.2', ruleRuns: 0, latencyMs: 1602, promptTokens: 356, completionTokens: 136, at: '2026-12-26 12:15:01' },
          { purpose: 'MATCH', name: '人岗匹配', does: '读档案和岗位要求，给出匹配分、优势和差距', handsTo: '匹配分回写到投递，HR 按它排序',
            output: '匹配分 95：Java 后端技能与岗位要求吻合', runs: 1, source: 'MODEL', model: 'glm-5.2', ruleRuns: 0, latencyMs: 2318, at: '2026-12-26 12:15:04' },
          { purpose: 'QUESTIONS', name: '面试出题', does: '读档案和岗位要求，定下面试的题目计划和参考答案', handsTo: '题目计划交给 AI 面试官和面试评价',
            output: '生成了 5 道题（技术基础 2、项目经验 2、综合素质 1）', runs: 1, source: 'RULE', model: null, ruleRuns: 1, fallbackReason: 'MODEL_ERROR', latencyMs: 12, at: '2026-12-26 12:15:05' },
          { purpose: 'INTERVIEW_CHAT', name: 'AI 面试官', does: '按题目计划逐题提问，看回答决定追问还是下一题', handsTo: '每一轮的问答都存下来，交给面试评价',
            output: '面试官提问 5 轮，其中追问 1 次，候选人回答 4 次', runs: 5, source: 'MODEL', model: 'glm-5.2', ruleRuns: 1, latencyMs: 8000, at: '2026-12-26 12:15:06' },
          { purpose: 'EVALUATE', name: '面试评价', does: '逐题对照参考答案核对问答记录，按固定权重算总分', handsTo: '分数和逐条依据存进面试评价',
            output: '还没有生成面试评价', runs: 0, source: null }] } },
      has: ['>智能体协作记录</view>', '这份投递依次经过下面几步，每一步的结果交给下一步使用',
            'tl-dot">1</view><view class="tl-head"><text class="tl-name">简历解析</text><text class="tag tag-green" style="margin:0;">大模型</text>',
            'tl-dot">2</view><view class="tl-head"><text class="tl-name">人岗匹配</text>', 'tl-dot tl-dot-rule">3</view><view class="tl-head"><text class="tl-name">面试出题</text><text class="tag tag-gray" style="margin:0;">本地规则</text>',
            'tl-dot">4</view><view class="tl-head"><text class="tl-name">AI 面试官</text>', 'tl-dot tl-dot-none">5</view><view class="tl-head"><text class="tl-name">面试评价</text>',
            '档案交给 人岗匹配、面试出题、AI 面试官', '读简历原文，整理成只有事实的候选人档案',
            '调用 1 次 · glm-5.2 · 1.6 秒 · 12-26 12:15', '调用 5 次 · 其中 1 次降级为本地规则 · glm-5.2 · 8.0 秒 · 12-26 12:15',
            '调用 1 次 · 其中 1 次降级为本地规则 · 12 毫秒 · 12-26 12:15', '还没有进行到这一步', '从简历原文里解析出 7 项技能'],
      // 本地规则那一步的圆点是灰色，大模型的是品牌色
      count: [['>大模型</text>', 3], ['>本地规则</text>', 1], ['class="agent-step tl-item"', 5], ['tl-dot-rule', 1], ['tl-dot-none', 1]],
      lacks: ['有结果，但没有逐次的调用记录'] },
    { page: 'pages/hr/applicant-detail.vue', name: '候选人详情：导入的投递有结果但没有调用日志',
      data: { detail: { status: 'VIEWED', matchScore: 80, matchSource: null }, questions: [], trace: { applicationId: 1, steps: [
          { purpose: 'PARSE_RESUME', name: '简历解析', does: 'd', handsTo: 'h', output: '这份投递没有关联简历', runs: 0, source: null },
          { purpose: 'MATCH', name: '人岗匹配', does: 'd', handsTo: 'h', output: '匹配分 80', runs: 0, source: 'MODEL' }] } },
      has: ['这份投递没有关联简历', '有结果，但没有逐次的调用记录', '还没有进行到这一步'],
      count: [['>大模型</text>', 1], ['有结果，但没有逐次的调用记录', 1]],
      lacks: ['调用 1 次', '降级'] },
    { page: 'pages/hr/applicant-detail.vue', name: '候选人详情：协作记录接口没返回时不显示这一块',
      data: { detail: { status: 'SUBMITTED', matchScore: 80, matchSource: 'MODEL' }, questions: [], trace: null },
      lacks: ['智能体协作记录', 'agent-step'] },

    { page: 'pages/seeker/applications.vue', name: '我的投递：展开一条的处理过程',
      data: { list: [
          { id: 1, status: 'INTERVIEWING', jobTitle: 'Java 后端', matchScore: 95, matchSource: 'MODEL', createdAt: old },
          { id: 2, status: 'SUBMITTED', jobTitle: '前端', matchScore: 60, matchSource: 'RULE', createdAt: old }],
        traces: { 1: { applicationId: 1, steps: [
          { purpose: 'PARSE_RESUME', name: '简历解析', does: '读简历原文，整理成候选人档案', handsTo: '档案交给 人岗匹配', output: '从简历原文里解析出 6 项技能：Java、MySQL、Redis、Spring Boot、Spring Cloud、微服务', runs: 1, source: 'MODEL', model: 'glm-5.2', ruleRuns: 0, latencyMs: 1602, at: '2026-12-26 12:15:01' },
          { purpose: 'MATCH', name: '人岗匹配', does: 'd', handsTo: 'h', output: '匹配分 95', runs: 1, source: 'MODEL', model: 'glm-5.2', latencyMs: 2318, at: '2026-12-26 12:15:04' },
          { purpose: 'QUESTIONS', name: '面试出题', does: 'd', handsTo: 'h', output: '生成了 5 道题（技术基础 2）', runs: 1, source: 'MODEL', latencyMs: 8068, at: '2026-12-26 12:15:12' },
          { purpose: 'INTERVIEW_CHAT', name: 'AI 面试官', does: 'd', handsTo: 'h', output: '面试官提问 2 轮，候选人回答 2 次', runs: 2, source: 'RULE', ruleRuns: 2, fallbackReason: 'NOT_CONFIGURED', latencyMs: 60, at: '2026-12-26 12:15:20' },
          { purpose: 'EVALUATE', name: '面试评价', does: 'd', handsTo: 'h', output: '还没有生成面试评价', runs: 0, source: null }] } } },
      has: ['>收起处理过程 ▴</text>', '>查看处理过程 ▾</text>', '这份投递依次经过下面几步，每一步的结果交给下一步使用',
            'tl-dot">1</view><view class="tl-head"><text class="tl-name">简历解析</text><text class="tag tag-green" style="margin:0;">大模型</text>',
            'tl-dot tl-dot-rule">4</view><view class="tl-head"><text class="tl-name">AI 面试官</text><text class="tag tag-gray" style="margin:0;">本地规则</text>', '调用 2 次 · 其中 2 次降级为本地规则 · 60 毫秒 · 12-26 12:15',
            '面试官提问 2 轮，候选人回答 2 次', '还没有进行到这一步'],
      count: [['class="tl-item trace-step"', 5], ['>查看处理过程 ▾</text>', 1], ['>收起处理过程 ▴</text>', 1]],
      // 求职者看到的是简版：不重复写“读什么、交给谁”
      lacks: ['读简历原文', '档案交给 人岗匹配', 'tl-hand', 'tl-desc'] },
    { page: 'pages/seeker/applications.vue', name: '我的投递：没点开时不显示处理步骤',
      data: { list: [{ id: 1, status: 'SUBMITTED', jobTitle: 'Java 后端', matchScore: 95, matchSource: 'MODEL', createdAt: old },
                     { id: 2, status: 'SUBMITTED', jobTitle: '前端', matchScore: 60, matchSource: 'RULE', createdAt: old }] },
      count: [['>查看处理过程 ▾</text>', 2]],
      lacks: ['简历解析', 'trace-step', '收起处理过程'] },
    { page: 'pages/seeker/applications.vue', name: '我的投递：筛选和进度条（录用的写已录用，不合适的写不合适，撤回的不显示进度）',
      data: { list: [
          { id: 1, status: 'SUBMITTED', jobTitle: 'A', createdAt: old },
          { id: 2, status: 'OFFER', jobTitle: 'B', createdAt: old },
          { id: 3, status: 'REJECTED', jobTitle: 'C', createdAt: old },
          { id: 4, status: 'WITHDRAWN', jobTitle: 'D', createdAt: old }] },
      has: ['tab">全部<text class="tab-count">4</text>', 'tab">进行中<text class="tab-count">1</text>', 'tab">已录用<text class="tab-count">1</text>', 'tab">已结束<text class="tab-count">2</text>',
            'class="current step"', 'class="done good step"', 'class="bad done step"', '>已录用</view>', '>不合适</view>'],
      // 四份投递里撤回的那份不显示进度条；录用和不合适的最后一步分别是绿色、红色
      count: [['class="steps"', 3], ['class="done step"', 6], ['class="done good step"', 1], ['class="bad done step"', 1], ['class="current step"', 1]] },
    { page: 'pages/seeker/applications.vue', name: '我的投递：接口没给企业名时不留一个空的“ · ”开头',
      data: { list: [{ id: 1, status: 'SUBMITTED', jobTitle: 'Java 后端', createdAt: old }] },
      has: ['app-sub">不限 · 薪资面议</view>'],
      lacks: ['> · '] },
    { page: 'pages/seeker/applications.vue', name: '我的投递：筛选“已结束”时只留下不合适和撤回的',
      data: { filter: 'ENDED', list: [
          { id: 1, status: 'SUBMITTED', jobTitle: '进行中的岗位', createdAt: old },
          { id: 2, status: 'REJECTED', jobTitle: '不合适的岗位', createdAt: old }] },
      has: ['不合适的岗位'],
      lacks: ['进行中的岗位'] },

    { page: 'pages/seeker/ai-interview.vue', name: '文字面试页：没有企业名时写明是谁在主持（大模型）',
      data: { id: 7, application: { jobTitle: 'Java 后端' },
        chat: { status: 'ACTIVE', sessionNo: 1, current: 1, questionCount: 5, source: 'MODEL', messages: [] } },
      has: ['muted">AI 面试官</view>'],
      lacks: ['本地规则'] },
    { page: 'pages/seeker/ai-interview.vue', name: '文字面试页：没有企业名、本地规则主持',
      data: { id: 7, application: { jobTitle: 'Java 后端' },
        chat: { status: 'ACTIVE', sessionNo: 1, current: 1, questionCount: 5, source: 'RULE', messages: [] } },
      has: ['muted">面试官（本地规则）</view>'],
      lacks: ['AI 面试官', 'AI 文字面试'] },
    { page: 'pages/seeker/ai-interview.vue', name: '文字面试页：题目进度格子',
      data: { id: 7, application: { jobTitle: 'Java 后端', companyName: '某某科技' },
        chat: { status: 'ACTIVE', sessionNo: 1, current: 3, questionCount: 5, source: 'MODEL', messages: [] } },
      has: ['class="q-dots"'],
      // 第 3 / 5 题：前两格填满，第三格是当前，后两格还空着
      count: [['class="done q-dot"', 2], ['class="current q-dot"', 1], ['class="q-dot"', 2]] },

    { page: 'pages/admin/home.vue', name: '管理员首页：有未读消息时在“消息”上显示条数',
      data: { unread: 3 },
      has: ['pill-dot', '3 条新消息'] },
    { page: 'pages/admin/home.vue', name: '管理员首页：没有未读消息时只写“消息”',
      data: {},
      has: ['🔔消息</view>'],
      lacks: ['条新消息', 'pill-dot'] },

    // ---- 智能助手：登录后的每个页面右下角的悬浮入口和聊天弹窗（components/assistant/assistant.vue）
    { page: ASSISTANT, name: '智能助手：没点开时只有右下角的悬浮按钮',
      data: { loggedIn: true },
      has: ['class="as-fab"'],
      lacks: ['as-sheet', 'as-input'] },
    { page: ASSISTANT, name: '智能助手：没登录时不显示',
      data: {}, storage: { token: '' },
      lacks: ['as-fab', 'as-sheet'] },
    { page: ASSISTANT, name: '智能助手：打开后还没有对话：欢迎语、例句、状态胶囊写模型名',
      data: { loggedIn: true, open: true, aiStatus: { text: 'glm-5.2', level: 'model' }, suggestions: ['我投了哪些岗位？', '给我推荐一些岗位'] },
      has: ['class="as-sheet"', 'class="as-status as-status-model"', '>glm-5.2</text>', '你好，我是智能助手', '>我投了哪些岗位？</text>', '>给我推荐一些岗位</text>',
        'placeholder="问我平台里的数据，或求职、招聘上的问题"', '回答由大模型生成，仅供参考；涉及的数据以页面里的为准。'],
      count: [['class="as-chip"', 2]],
      lacks: ['正在想…', 'as-msg'] },
    { page: ASSISTANT, name: '智能助手：智能服务没在运行时胶囊如实写',
      data: { loggedIn: true, open: true, aiStatus: { text: '智能服务未运行', level: 'down' } },
      has: ['class="as-status as-status-down"', '>智能服务未运行</text>'] },
    { page: ASSISTANT, name: '智能助手：对话里的问话在右边、回答在左边，带来源和查了哪个数据',
      data: { loggedIn: true, open: true, ...assistantView },
      has: ['class="as-msg as-msg-mine"', 'class="as-msg as-msg-ai"', '我投了哪些岗位</text>', '你投了 2 个岗位。</text>', '>glm-5.2</text>',
        '查了：我的投递', '>规则</text>', 'class="as-src rule"', '查了：我的面试'],
      // 退回本地规则的原因写在气泡下面
      count: [['class="as-fallback">大模型被限流了，以下内容由本地规则计算，稍后再试会恢复', 1]],
      lacks: ['你好，我是智能助手', 'as-chip', '正在想…'] },
    { page: ASSISTANT, name: '智能助手：智能服务没在运行时那句固定的话下面不加“退回规则”的说明',
      data: { loggedIn: true, open: true, conversation: { id: 7 }, messages: [{ id: 2, role: 'ASSISTANT', content: '智能服务暂时没有回应，请稍后再试。', source: 'RULE',
        aiMeta: { source: 'RULE', model: null, fallbackReason: null } }] },
      has: ['>规则</text>', '智能服务暂时没有回应，请稍后再试。</text>'],
      lacks: ['as-fallback', '本地规则计算'] },
    { page: ASSISTANT, name: '智能助手：老数据没有来源标记时气泡上不乱标',
      data: { loggedIn: true, open: true, conversation: { id: 7 }, messages: [{ id: 2, role: 'ASSISTANT', content: '以前的一句话' }] },
      has: ['以前的一句话</text>'],
      lacks: ['as-src', 'as-meta', '大模型</text>', '规则</text>'] },
    { page: ASSISTANT, name: '智能助手：等回答、还没开口：三个点在跳',
      data: { loggedIn: true, open: true, ...assistantView, sending: true, partial: '' },
      has: ['正在想…', 'id="as-bottom"', 'scroll-into-view="as-bottom"'],
      count: [['class="as-dot"', 3]],
      lacks: ['as-caret'] },
    { page: ASSISTANT, name: '智能助手：等回答、已经开口：显示说出来的部分和光标',
      data: { loggedIn: true, open: true, ...assistantView, sending: true, partial: '你投了 2 个' },
      has: ['>你投了 2 个</text><text class="as-caret"></text>', 'id="as-bottom"'],
      lacks: ['正在想…', 'as-dot'] },
    { page: ASSISTANT, name: '智能助手：有新消息时滚到最后一条',
      data: { loggedIn: true, open: true, ...assistantView },
      has: ['scroll-into-view="as-m-4"', 'id="as-m-4"'] },
    { page: ASSISTANT, name: '智能助手：历史对话列表',
      data: { loggedIn: true, open: true, showHistory: true, historyLoaded: true, conversation: { id: 7 },
        history: [{ id: 7, title: '我投了哪些岗位', messageCount: 4, updatedAt: fresh },
          { id: 5, title: '', messageCount: 2, updatedAt: '2026-12-20T09:00:00' }] },
      has: ['class="active as-hist"', '>我投了哪些岗位</view>', '4 条消息 · 刚刚', '（没有标题）', '2 条消息 · 2026-12-20', 'class="active as-head-btn"'],
      count: [['class="active as-hist"', 1], ['class="as-hist"', 1]],
      lacks: ['你好，我是智能助手', 'as-msg'] },
    { page: ASSISTANT, name: '智能助手：历史对话还在读取 / 一个都没有',
      data: { loggedIn: true, open: true, showHistory: true, historyLoaded: false, history: [] },
      has: ['正在读取…'],
      lacks: ['还没有历史对话'] },
    { page: ASSISTANT, name: '智能助手：历史对话一个都没有',
      data: { loggedIn: true, open: true, showHistory: true, historyLoaded: true, history: [] },
      has: ['还没有历史对话'],
      lacks: ['正在读取…'] },
    { page: ASSISTANT, name: '智能助手：对话没能加载出来时给重试',
      data: { loggedIn: true, open: true, loadError: '网络异常，请检查后端服务是否启动' },
      has: ['class="as-error"', '网络异常，请检查后端服务是否启动', '>重试</text>'],
      lacks: ['你好，我是智能助手'] }
];

let failed = 0;
// 文案用例在 try 里面定义，统计总数时要拿到它的个数
let textCaseCount = 0;
let logicCaseCount = 0;
let flowCaseCount = 0;
try {
    for (const testCase of cases) {
        if (testCase.storage) globalThis.uni.getStorageSync = (key) => testCase.storage[key] ?? '';
        const html = await render(testCase.page, testCase.data);
        if (testCase.storage) globalThis.uni.getStorageSync = defaultStorage;
        const problems = [];
        for (const text of testCase.has || []) {
            if (!html.includes(text)) problems.push(`缺少「${text}」`);
        }
        for (const text of testCase.lacks || []) {
            if (html.includes(text)) problems.push(`不该出现「${text}」`);
        }
        for (const [text, times] of testCase.count || []) {
            const actual = html.split(text).length - 1;
            if (actual !== times) problems.push(`「${text}」出现 ${actual} 次，应为 ${times} 次`);
        }
        if (problems.length) {
            failed++;
            console.log(`✗ ${testCase.name}`);
            problems.forEach((problem) => console.log(`    ${problem}`));
            // 设置 FULL=1 时打印整段渲染结果，方便看被截掉的后半段
            console.log('    渲染结果: ' + (process.env.FULL ? html : html.slice(0, 1800)));
        } else {
            console.log(`✓ ${testCase.name}`);
        }
    }
    // format.js 里文字面试的文案单独核对，页面用例覆盖不到的边界放在这里
    const fmt = await import(formatUrl);
    const textCases = [
        ['chatProgressText(undefined)', fmt.chatProgressText(undefined), '未开始'],
        ['chatProgressText({status:NONE})', fmt.chatProgressText({ status: 'NONE' }), '未开始'],
        ['chatProgressText 只有状态', fmt.chatProgressText({ status: 'ACTIVE' }), '文字面试 · 进行中'],
        ['chatProgressText 题号不超过题数', fmt.chatProgressText({ status: 'ACTIVE', current: 9, questionCount: 5, source: 'MODEL' }), 'AI 文字面试 · 进行中，第 5 / 5 题'],
        ['chatProgressText 已结束', fmt.chatProgressText({ status: 'FINISHED', current: 5, questionCount: 5, source: 'RULE' }), '文字面试（本地规则） · 已结束，作答到第 5 / 5 题'],
        ['chatProgressText 未知状态', fmt.chatProgressText({ status: 'PAUSED', questionCount: 3, current: 1 }), '文字面试 · PAUSED，第 1 / 3 题'],
        ['chatEntryText', [fmt.chatEntryText(undefined), fmt.chatEntryText('NONE'), fmt.chatEntryText('ACTIVE'), fmt.chatEntryText('FINISHED')].join('|'), '开始面试|开始面试|继续面试|查看面试记录'],
        ['chatMeta 开场', fmt.chatMeta({ action: 'ask', questionNo: 1 }), '第 1 题'],
        ['chatMeta 追问', fmt.chatMeta({ action: 'probe', questionNo: 2 }), '第 2 题 · 追问'],
        ['chatMeta 下一题', fmt.chatMeta({ action: 'move_on', questionNo: 3 }), '第 3 题'],
        ['chatMeta 结束', fmt.chatMeta({ action: 'wrap_up', questionNo: 5 }), '结束'],
        ['chatMeta 没有 action', fmt.chatMeta({ questionNo: 2 }), '第 2 题'],
        ['chatSourceText', [fmt.chatSourceText('MODEL'), fmt.chatSourceText('RULE'), fmt.chatSourceText(null), fmt.chatSourceText('')].join('|'), 'AI 生成|模板话术||'],
        ['relevanceText', ['on_topic', 'partial', 'off_topic', 'unparsed', 'weird', undefined].map(fmt.relevanceText).join('|'), '对题|部分对题|答非所问|无法核对|weird|'],
        ['relevanceClass', ['on_topic', 'partial', 'off_topic', 'unparsed', undefined].map(fmt.relevanceClass).join('|'), 'tag-green|tag-orange|tag-red|tag-red|tag-red'],
        ['flagText', ['injection', 'keyword_dump', 'refusal', 'vague', 'empty', 'short', 'x', null].map(fmt.flagText).join('|'), '夹带指令|堆砌术语|表示不会|空话套话|过短|偏短|x|'],
        ['recallText 没有说明', [fmt.recallText(undefined), fmt.recallText(null), fmt.recallText({})].join('|'), '||'],
        ['recallText 有方向', fmt.recallText({ directions: ['前端开发'], total: 47, recalled: 10 }), '按你的技能方向（前端开发）从 47 个在招岗位里选出 10 个再排序'],
        ['recallText 没有方向', fmt.recallText({ directions: [], total: 300, recalled: 10 }), '没有推断出技能方向，从 300 个在招岗位里选出 10 个再排序'],
        ['detailLabel', ['MODEL', 'RULE', null, 'x'].map(fmt.detailLabel).join('|'), 'AI 整理|本地规则整理||'],
        ['detailNote', ['MODEL', 'RULE', null].map(fmt.detailNote).join('|'), '由大模型根据岗位原文整理，完整的岗位职责和任职要求见下方原文|大模型不可用，这里只按句子拆分了岗位职责，完整内容见下方原文|由招聘方填写'],
        ['detailDraftNote', [MODEL_NOTE, RULE_NOTE, ERROR_NOTE, {}, null].map(fmt.detailDraftNote).join('|'),
            '已由大模型整理，请逐条核对、修改后再保存；不改的话详情页会标“AI 整理”|未配置大模型，只按句子拆分了岗位职责，其余几项请自己填写|大模型调用失败，只按句子拆分了岗位职责，其余几项请自己填写||'],
        ['agentStepLabel', ['MODEL', 'RULE', null, 'x'].map((source) => fmt.agentStepLabel({ source })).join('|') + '|' + fmt.agentStepLabel(null), '大模型|本地规则|||'],
        ['agentStepMeta', [
            fmt.agentStepMeta({ runs: 0 }),
            fmt.agentStepMeta({ runs: 0, source: 'MODEL' }),
            fmt.agentStepMeta({ runs: 1 }),
            fmt.agentStepMeta({ runs: 3, ruleRuns: 1, model: 'glm-5.2', latencyMs: 5200, at: '2026-12-26 12:15:01' }),
            fmt.agentStepMeta({ runs: 1, latencyMs: 12 }),
            fmt.agentStepMeta(null)].join('|'),
            '还没有进行到这一步|有结果，但没有逐次的调用记录|调用 1 次|调用 3 次 · 其中 1 次降级为本地规则 · glm-5.2 · 5.2 秒 · 12-26 12:15|调用 1 次 · 12 毫秒|'],
        // 相对时间：“刚刚 / n 分钟前 / n 小时前 / n 天前”，超过 7 天或还没到的时间写完整时间
        ['agoText', [fmt.agoText(''), fmt.agoText(localIso(new Date())), fmt.agoText(localIso(new Date(Date.now() - 5 * 60000))),
            fmt.agoText(localIso(new Date(Date.now() - 3 * 3600000))), fmt.agoText(localIso(new Date(Date.now() - 2 * 86400000))),
            fmt.agoText('2026-12-01T09:00:00'), fmt.agoText('2099-01-01T09:00:00')].join('|'),
            '|刚刚|5 分钟前|3 小时前|2 天前|2026-12-01|2099-01-01 09:00'],
        // 面试时间：“今天 14:30”“明天 09:00”“周三 09:00”，再远的写“12-28 14:00”
        ['whenText', ...(() => {
            const at = (days, h, m) => { const d = new Date(); d.setDate(d.getDate() + days); d.setHours(h, m, 0, 0); return d }
            const week = ['周日', '周一', '周二', '周三', '周四', '周五', '周六']
            const two = (n) => String(n).padStart(2, '0')
            const far = at(10, 14, 0)
            return [
                [fmt.whenText(''), fmt.whenText(localIso(at(0, 14, 30))), fmt.whenText(localIso(at(1, 9, 0))),
                    fmt.whenText(localIso(at(3, 9, 5))), fmt.whenText(localIso(far)), fmt.whenText('2026-12-01T09:00:00'), fmt.whenText('x')].join('|'),
                ['|今天 14:30|明天 09:00|' + week[at(3, 9, 5).getDay()] + ' 09:05|' + two(far.getMonth() + 1) + '-' + two(far.getDate()) + ' 14:00|12-01 09:00|x'].join('')
            ]
        })()],
        // 投递进度条：四个点各自的状态
        ['APP_STEP_LABELS', fmt.APP_STEP_LABELS.join(','), '已投递,已查看,面试中,结果'],
        ['appSteps', ['SUBMITTED', 'VIEWED', 'INTERVIEWING', 'OFFER', 'REJECTED', 'WITHDRAWN', 'x'].map((s) => fmt.appSteps(s).join(',')).join('|'),
            'current,,,|done,current,,|done,done,current,|done,done,done,done good|done,done,done,done bad|current,,,|,,,'],
        ['appLastStep', ['OFFER', 'REJECTED', 'SUBMITTED', undefined].map(fmt.appLastStep).join('|'), '已录用|不合适|结果|结果'],
        // 是否推荐投递：匹配分按区间给一句结论；没有分时不显示
        ['matchAdvice', [fmt.matchAdvice(null), fmt.matchAdvice(0), fmt.matchAdvice(40), fmt.matchAdvice(59), fmt.matchAdvice(60), fmt.matchAdvice(74), fmt.matchAdvice(75), fmt.matchAdvice(100)]
            .map((a) => (a ? a.level + ':' + a.label : '无')).join('|'),
            '无|no:暂不推荐|no:暂不推荐|no:暂不推荐|maybe:可以一试|maybe:可以一试|yes:推荐投递|yes:推荐投递'],
        ['chatCompleted', ['INTERVIEWING', 'OFFER', 'SUBMITTED', 'VIEWED', 'REJECTED', undefined, ''].map(fmt.chatCompleted).join('|'), 'true|true|false|false|false|false|false'],
        // 降级成规则的原因分得细：限流、超时过一会儿再试就好；没配 Key、返回格式不对要找管理员
        ['aiNote', [RULE_NOTE, ERROR_NOTE, { source: 'RULE', fallbackReason: 'RATE_LIMITED' }, { source: 'RULE', fallbackReason: 'TIMEOUT' },
            { source: 'RULE', fallbackReason: 'BAD_RESPONSE' }, MODEL_NOTE, {}, null].map(fmt.aiNote).join('|'),
            '未配置大模型，以下内容由本地规则计算|大模型调用失败，以下内容由本地规则计算|大模型被限流了，以下内容由本地规则计算，稍后再试会恢复|'
            + '大模型响应超时，以下内容由本地规则计算，稍后再试会恢复|大模型返回的内容格式不对，以下内容由本地规则计算|||'],
        ['aiModelTitle', [fmt.aiModelTitle('MODEL', '面试评价', MODEL_NOTE), fmt.aiModelTitle('MODEL', '面试评价', { source: 'MODEL' }),
            fmt.aiModelTitle('RULE', '面试评价', MODEL_NOTE), fmt.aiModelTitle('', '面试评价', MODEL_NOTE)].join('|'),
            'AI 面试评价 · deepseek-chat|AI 面试评价|面试评价（本地规则）|面试评价'],
        ['aiStatusView', [AI_UP, { agentService: 'UP', chat: { configured: false } }, { agentService: 'UP' }, { agentService: 'DOWN' }, null].map((s) => JSON.stringify(fmt.aiStatusView(s))).join('|'),
            '{"text":"glm-5.2","level":"model"}|{"text":"本地规则","level":"rule"}|{"text":"本地规则","level":"rule"}|{"text":"智能服务未运行","level":"down"}|{"text":"智能服务未运行","level":"down"}'],
        ['aiStatusDetail', [AI_UP, { agentService: 'UP', configSource: 'env', chat: { configured: true, model: 'glm-5.2' }, embedding: { configured: false } },
            { agentService: 'UP', chat: { configured: true, model: 'glm-5.2' } }, { agentService: 'DOWN' }, null].map(fmt.aiStatusDetail).join('¦'),
            '对话模型：glm-5.2（open.bigmodel.cn）\n向量化模型：embedding-3（open.bigmodel.cn）\n配置来自：backend/secrets.env¦'
            + '对话模型：glm-5.2\n向量化模型：未配置\n配置来自：环境变量¦对话模型：glm-5.2\n向量化模型：未配置¦'
            + '智能服务（agent-service）没有在运行。推荐、匹配、面试评价等功能暂时拿不到结果，请启动后再试。¦'
            + '智能服务（agent-service）没有在运行。推荐、匹配、面试评价等功能暂时拿不到结果，请启动后再试。'],
        ['aiPartText', [AI_UP.chat, { configured: false }, null, { configured: true, model: 'm' }].map(fmt.aiPartText).join('|'), 'glm-5.2（open.bigmodel.cn）|未配置|未配置|m'],
        ['aiProbeText', [
            fmt.aiProbeText({ ok: true, latencyMs: 812, reply: '正常' }),
            fmt.aiProbeText({ ok: true, latencyMs: 640, dimensions: 2048 }),
            fmt.aiProbeText({ ok: false, latencyMs: 30000, error: '大模型服务调用失败：HTTP 429' }),
            fmt.aiProbeText({ ok: false, latencyMs: 10 }), fmt.aiProbeText({ ok: true, latencyMs: 5 }), fmt.aiProbeText(null)].join('|'),
            '连通 · 812 ms · 回复“正常”|连通 · 640 ms · 2048 维|连不上 · 30000 ms · 大模型服务调用失败：HTTP 429|连不上 · 10 ms|连通 · 5 ms|'],
        ['generatedAgoText', [fmt.generatedAgoText(Date.now() - 5 * 60000, true), fmt.generatedAgoText(Date.now() - 5 * 60000, false),
            fmt.generatedAgoText(0, true), fmt.generatedAgoText('x', true)].join('|'), '5 分钟前生成|||'],
        ['reviewTypeText', ['evaluation_mismatch', 'score_inconsistent', 'quote_not_found', 'resume_conflict', 'answer_conflict', 'other', 'x', undefined].map(fmt.reviewTypeText).join('|'),
            '评价与回答不符|分数与点评矛盾|引用找不到出处|简历与回答矛盾|前后回答矛盾|需要核对|需要核对|需要核对'],
        ['reviewSeverityText', ['high', 'medium', 'low', 'x', undefined].map(fmt.reviewSeverityText).join('|'), '重点|建议核对|提示|建议核对|建议核对'],
        // 智能助手的悬浮入口：该接的 23 个页面都接了、而且只接一次；登录、注册、文字面试页不接
        ...ASSISTANT_PAGES.map((p) => [`智能助手入口 ${p}`, String((readFileSync(join(frontend, 'pages', p + '.vue'), 'utf8').match(/<assistant \/>/g) || []).length), '1']),
        ...['login/login', 'register/seeker', 'register/hr', 'seeker/ai-interview'].map((p) => [`智能助手入口 ${p}（不接）`, /<assistant/.test(readFileSync(join(frontend, 'pages', p + '.vue'), 'utf8')), false])
    ];
    textCaseCount = textCases.length;
    for (const [name, actual, expected] of textCases) {
        if (actual !== expected) {
            failed++;
            console.log(`✗ 文案 ${name}：得到「${actual}」，应为「${expected}」`);
        } else {
            console.log(`✓ 文案 ${name}`);
        }
    }
    // paging.js 的分页逻辑单独核对：请求顺序、过期响应丢弃、回到页面时静默刷新（页面用例只渲染初始状态，看不到这些）
    const paging = await import(pagingUrl);
    const logic = [];
    // 断言时先存一份快照，免得后面用例改了同一个数组、失败信息跟着变
    const check = (name, actual, expected) => logic.push({ name, ok: JSON.stringify(actual) === JSON.stringify(expected), actual: JSON.parse(JSON.stringify(actual)), expected });
    const deferred = () => { let resolve; const promise = new Promise((res) => { resolve = res }); return { promise, resolve } };
    const pageOf = (n, total) => ({ records: [n * 10, n * 10 + 1, n * 10 + 2], total });
    const newVm = (listKey = 'list') => ({ [listKey]: [], page: 1, size: 3, hasMore: false, loading: false, total: 0 });
    {
        const vm = newVm(); const asked = [];
        const fetch = (p) => { asked.push(p); return Promise.resolve(pageOf(p, 7)) };
        await paging.loadPage(vm, true, fetch);
        check('首次加载', [vm.list, vm.total, vm.hasMore, vm.page, vm.loading, asked], [[10, 11, 12], 7, true, 2, false, [1]]);
        await paging.loadPage(vm, false, fetch);
        check('加载更多接着往后排', [vm.list.length, vm.list.slice(3), vm.page, asked], [6, [20, 21, 22], 3, [1, 2]]);
        vm.loading = true; await paging.loadPage(vm, false, fetch); vm.loading = false;
        check('上一页还没取完时不重复取', asked, [1, 2]);
    }
    {
        const vm = newVm(); const calls = [];
        const fetch = () => { const d = deferred(); calls.push(d); return d.promise };
        const first = paging.loadPage(vm, true, fetch);
        const second = paging.loadPage(vm, true, fetch);
        check('换筛选不用等上一次取完', [calls.length, vm.loading, vm.list], [2, true, []]);
        calls[0].resolve({ records: [1], total: 5 }); await first;
        check('先发后到的响应丢掉，加载状态不提前结束', [vm.list, vm.loading], [[], true]);
        calls[1].resolve({ records: [9], total: 5 }); await second;
        check('以最后一次筛选为准', [vm.list, vm.loading, vm.hasMore, vm.page], [[9], false, true, 2]);
    }
    {
        const vm = newVm(); const asked = [];
        const fetch = (p) => { asked.push(p); return Promise.resolve(pageOf(p, 30)) };
        await paging.loadPage(vm, true, fetch); await paging.loadPage(vm, false, fetch);
        asked.length = 0;
        await paging.refreshPages(vm, fetch);
        check('静默刷新：重新取已加载的两页', [asked, vm.list.length, vm.page, vm.hasMore], [[1, 2], 6, 3, true]);
        check('静默刷新：不进入加载中状态（不闪骨架屏）', vm.loading, false);
        asked.length = 0;
        await paging.refreshPages(vm, fetch);
        check('两页都加载过时刷新两页', [asked, vm.list.length, vm.page], [[1, 2], 6, 3]);
        const fresh = newVm(); const asked2 = [];
        await paging.refreshPages(fresh, (p) => { asked2.push(p); return Promise.resolve(pageOf(p, 3)) });
        check('一页都没加载过时刷新第一页', [asked2, fresh.list.length, fresh.page], [[1], 3, 2]);
        asked.length = 0; vm.page = 61; vm.list = [];
        await paging.refreshPages(vm, fetch);
        check('翻得很深时最多重新取 10 页', [asked.length, asked[0], asked[9], vm.page], [10, 1, 10, 11]);
    }
    {
        // 每页 8 条、共 15 条：第二页刚好取完，页码停在 2；刷新时仍要把两页都取回来
        const vm = { ...newVm(), size: 8 }; const asked = [];
        const fetch = (p) => { asked.push(p); return Promise.resolve({ records: Array.from({ length: p === 1 ? 8 : 7 }, (_, i) => p * 10 + i), total: 15 }) };
        await paging.loadPage(vm, true, fetch); await paging.loadPage(vm, false, fetch);
        check('最后一页刚好取完', [vm.list.length, vm.page, vm.hasMore], [15, 2, false]);
        asked.length = 0;
        await paging.refreshPages(vm, fetch);
        check('刷新时按条数折算出两页', [asked, vm.list.length, vm.hasMore], [[1, 2], 15, false]);
    }
    {
        const vm = newVm();
        await paging.loadPage(vm, true, (p) => Promise.resolve(pageOf(p, 30)));
        const oldList = vm.list;
        await paging.refreshPages(vm, () => Promise.reject(new Error('网络异常')));
        check('刷新失败时旧列表原样保留', [vm.list === oldList, vm.loading, vm.page], [true, false, 2]);
    }
    {
        const vm = newVm();
        await paging.loadPage(vm, true, (p) => Promise.resolve(pageOf(p, 30)));
        const late = deferred();
        const refreshing = paging.refreshPages(vm, () => late.promise);
        const reset = paging.loadPage(vm, true, () => Promise.resolve({ records: [77], total: 1 }));
        await reset; late.resolve(pageOf(1, 1)); await refreshing;
        check('刷新途中换了筛选：刷新结果丢弃', [vm.list, vm.hasMore, vm.page, vm.loading], [[77], false, 1, false]);
    }
    {
        const vm = newVm();
        await paging.loadPage(vm, true, () => Promise.reject(new Error('x')));
        check('请求失败后不再处于加载中', [vm.loading, vm.list, vm.hasMore], [false, [], false]);
    }
    {
        const vm = newVm('jobs');
        await paging.loadPage(vm, true, (p) => Promise.resolve(pageOf(p, 9)), 'jobs');
        await paging.refreshPages(vm, (p) => Promise.resolve(pageOf(p, 3)), 'jobs');
        check('列表名可以换成 jobs', [vm.jobs.length, vm.page, vm.hasMore, vm.total], [3, 2, false, 3]);
    }
    logicCaseCount = logic.length;
    for (const item of logic) {
        if (!item.ok) {
            failed++;
            console.log(`✗ 分页 ${item.name}：得到 ${JSON.stringify(item.actual)}，应为 ${JSON.stringify(item.expected)}`);
        } else {
            console.log(`✓ 分页 ${item.name}`);
        }
    }

    // 文字面试页“点发送”之后的几步单独跑一遍：渲染用例看的是某一刻的页面，看不到这几步之间状态怎么变。
    // 这里出过一次问题：开始轮询时顺手把“面试官在想”清掉了，页面上一直没有等待提示，流式的文字也取不到，
    // 而渲染用例里是直接把 typing 设成 true 的，所以没发现
    const flow = [];
    const flowCheck = (name, actual, expected) => flow.push({ name, ok: JSON.stringify(actual) === JSON.stringify(expected), actual, expected });
    const drain = () => new Promise((resolve) => setImmediate(resolve));
    // 不渲染，把页面的 data、方法、计算属性拼成一个和页面上一样的 vm
    const pageVm = (component, data) => {
        const vm = reactive({ ...component.data(), ...data, $nextTick: (fn) => nextTick(fn) });
        for (const [name, fn] of Object.entries(component.methods || {})) vm[name] = fn.bind(vm);
        for (const [name, fn] of Object.entries(component.computed || {})) Object.defineProperty(vm, name, { enumerable: true, get: () => fn.call(vm) });
        return vm;
    };
    {
        const component = await loadPage('pages/seeker/ai-interview.vue');
        // 计时器排进队列，想让它们走一步再走；逐字显示用的 interval 只登记不触发
        const timers = [];
        const saved = { setTimeout: globalThis.setTimeout, clearTimeout: globalThis.clearTimeout, setInterval: globalThis.setInterval, clearInterval: globalThis.clearInterval };
        globalThis.setTimeout = (fn) => { const timer = { fn, alive: true }; timers.push(timer); return timer; };
        globalThis.clearTimeout = (timer) => { if (timer) timer.alive = false; };
        globalThis.setInterval = (fn) => { const timer = { fn, alive: true }; timers.push(timer); return timer; };
        globalThis.clearInterval = (timer) => { if (timer) timer.alive = false; };
        const fire = async () => {
            const i = timers.findIndex((timer) => timer.alive);
            if (i >= 0) timers.splice(i, 1)[0].fn();
            await drain();
        };
        const first = { id: 1, role: 'INTERVIEWER', action: 'ask', questionNo: 1, content: '第一个问题', source: null };
        const content = '我给关键字段加了联合索引';
        const full = '你提到加了索引，能说说为什么选联合索引吗？';
        const active = (messages) => ({ id: 7, chat: { status: 'ACTIVE', current: 1, questionCount: 5, source: 'MODEL', messages } });
        try {
            const asked = [];
            const send = deferred();
            const states = [{ phase: 'thinking', partial: '' }, { phase: 'speaking', partial: full.slice(0, 9) }, { phase: 'speaking', partial: full.slice(0, 17) }];
            globalThis.__stub = {
                post: (url, body) => { asked.push(['post', url, body]); return send.promise; },
                getSilent: (url, params) => { asked.push(['getSilent', url, params]); return Promise.resolve(states.shift()); }
            };
            const vm = pageVm(component, active([first]));
            vm.draft = '  ' + content + '  ';
            vm.send();
            flowCheck('点发送：回答立刻出现在右边，输入框清空，进入“面试官在想”', [vm.typing, vm.pending.map((p) => p.content), vm.draft], [true, [content], '']);
            flowCheck('发出的是去掉首尾空格的回答', asked, [['post', '/biz/interviews/chat/send', { applicationId: 7, content }]]);
            vm.send();
            flowCheck('等回复期间再点发送不会重复发', asked.length, 1);
            await drain();
            flowCheck('对话区滚到面试官的气泡', vm.anchor, 'typing');
            await fire();
            flowCheck('开始取面试官已经说出来的部分', asked[1], ['getSilent', '/biz/interviews/chat/streaming', { applicationId: 7 }]);
            flowCheck('面试官还没开口：气泡里是“正在思考”', vm.partial, '');
            await fire();
            flowCheck('开口后把已经说出来的部分放进气泡', vm.partial, full.slice(0, 9));
            await fire();
            flowCheck('每取一次就多显示一些', vm.partial, full.slice(0, 17));
            send.resolve(active([first, { id: 2, role: 'CANDIDATE', action: null, questionNo: 1, content, source: null },
                { id: 3, role: 'INTERVIEWER', action: 'probe', questionNo: 1, content: full, source: 'MODEL' }]).chat);
            await drain();
            await drain();
            flowCheck('回复落库后：等待结束，先显示的那条回答换成落库的', [vm.typing, vm.pending.length, vm.partial, vm.messages.length], [false, 0, '', 3]);
            flowCheck('最后一句话从已经显示过的地方接着放，不从头重放', [vm.reveal, vm.shownMessages[2].content], [17, full.slice(0, 17)]);
            flowCheck('不再排下一次轮询', [vm.streamTimer, timers.filter((timer) => timer.alive).length], [null, 1]);
            // 面试官没回复上（请求失败）：先显示的回答撤回，内容放回输入框，可以直接重发
            globalThis.__stub = { post: () => Promise.reject(new Error('网络异常')), getSilent: () => Promise.resolve({ phase: 'thinking', partial: '' }) };
            timers.length = 0;
            const retry = pageVm(component, active([first]));
            retry.draft = content;
            retry.send();
            await drain();
            await drain();
            flowCheck('发送失败：回答撤回、放回输入框、等待结束', [retry.typing, retry.pending.length, retry.draft], [false, 0, content]);
            flowCheck('发送失败后不会再轮询', timers.filter((timer) => timer.alive).length, 0);

            // 开始面试：开场白也是面试官流式说的——等的时候先取已经说出来的部分，落库后从那里接着放
            timers.length = 0;
            const opening = '你好，我是「Java 后端」岗位的 AI 面试官。第一个问题（技术基础）：说说 JVM';
            const start = deferred();
            const openingStates = [{ phase: 'thinking', partial: '' }, { phase: 'speaking', partial: opening.slice(0, 6) }];
            const openingAsked = [];
            globalThis.__stub = {
                post: (url, body) => { openingAsked.push(['post', url, body]); return start.promise; },
                getSilent: (url, params) => { openingAsked.push(['getSilent', url, params]); return Promise.resolve(openingStates.shift()); }
            };
            const fresh = pageVm(component, { id: 7, chat: null, application: { jobTitle: 'Java 后端' } });
            fresh.start();
            flowCheck('开始面试：进入“面试官在想”，发出开始请求', [fresh.starting, fresh.typing, fresh.partial, openingAsked[0]],
                [true, true, '', ['post', '/biz/interviews/chat/start', { applicationId: 7 }]]);
            await drain();
            await fire();
            flowCheck('开始面试：取开场白已经说出来的部分', openingAsked[1], ['getSilent', '/biz/interviews/chat/streaming', { applicationId: 7 }]);
            flowCheck('开始面试：还没开口时气泡里是空的', fresh.partial, '');
            await fire();
            flowCheck('开始面试：开口后把已经说出来的部分放进气泡', fresh.partial, opening.slice(0, 6));
            start.resolve({ status: 'ACTIVE', sessionNo: 1, current: 1, questionCount: 5, source: 'MODEL',
                messages: [{ id: 1, role: 'INTERVIEWER', action: 'ask', questionNo: 1, content: opening, source: 'MODEL' }] });
            await drain();
            await drain();
            flowCheck('开场白落库后：等待结束，记录换上来', [fresh.starting, fresh.typing, fresh.partial, fresh.messages.length, fresh.loadError], [false, false, '', 1, '']);
            flowCheck('开场白从已经显示过的地方接着放，不从头重放', [fresh.reveal, fresh.shownMessages[0].content], [6, opening.slice(0, 6)]);
            // 开场白没生成出来：撤掉等待，页面中间给重试
            globalThis.__stub = { post: () => Promise.reject(new Error('timeout')), getSilent: () => Promise.resolve({ phase: 'thinking', partial: '' }) };
            timers.length = 0;
            const failedStart = pageVm(component, { id: 7, chat: null, application: {} });
            failedStart.start();
            await drain();
            await drain();
            flowCheck('开场白没生成出来：等待结束，给出重试', [failedStart.starting, failedStart.typing, failedStart.loadError], [false, false, '开场白没能生成出来，请重试']);
            flowCheck('开场白失败后不再轮询', timers.filter((timer) => timer.alive).length, 0);
        } finally {
            Object.assign(globalThis, saved);
            delete globalThis.__stub;
        }
    }
    // 求职者首页：筛选小窗的几步（打开、选、确定、取消、清空）和“换一批”、大模型状态
    {
        const component = await loadPage('pages/seeker/home.vue');
        const asked = [];
        try {
            globalThis.__stub = {
                get: (url, params) => { asked.push(['get', url, params]); return new Promise(() => {}); },
                getSilent: (url, params) => { asked.push(['getSilent', url, params]); return Promise.resolve(PANEL); }
            };
            const vm = pageVm(component, { keyword: 'Java', city: '上海', category: '后端开发',
                filters: { education: '本科', experience: '', salary: '', nature: '' }, filterPanel: PANEL });
            vm.openFilter();
            flowCheck('打开筛选小窗：里面先显示已生效的条件，并按当前关键词、城市、类别统计各条件的岗位数',
                [vm.showFilter, vm.draftFilters, asked[0]],
                [true, { education: '本科', experience: '', salary: '', nature: '' }, ['getSilent', '/biz/jobs/filters', { keyword: 'Java', city: '上海', category: '后端开发' }]]);
            await drain();
            flowCheck('各条件的岗位数统计回来', [vm.filterPanel.total, vm.filterGroups.length, vm.filterGroups[0].options.length], [352, 4, 5]);
            vm.pickFilter('education', '硕士');
            vm.pickFilter('nature', '国企');
            flowCheck('小窗里点一项：换一个选项、再选另一组里的一项', [vm.draftFilters.education, vm.draftFilters.nature], ['硕士', '国企']);
            vm.pickFilter('nature', '国企');
            flowCheck('再点一次已经选中的就回到“不限”', vm.draftFilters.nature, '');
            vm.pickFilter('education', '博士');
            flowCheck('没有岗位的选项点不动', vm.draftFilters.education, '硕士');
            flowCheck('小窗里的选择还没生效：主页面的筛选没变', [vm.filters.education, vm.filterCount], ['本科', 1]);
            vm.applyFilter();
            flowCheck('点“查看岗位”：小窗关掉，条件生效，带着四项筛选从第一页重新取',
                [vm.showFilter, vm.filters, asked[1]],
                [false, { education: '硕士', experience: '', salary: '', nature: '' },
                    ['get', '/biz/jobs/list', { keyword: 'Java', city: '上海', category: '后端开发', page: 1, size: 6, education: '硕士', experience: '', salary: '', nature: '' }]]);
            vm.removeFilter('education');
            flowCheck('主页面点一条词条：取消这一条并重新取', [vm.filters.education, vm.activeFilters.length, asked[2][2].education], ['', 0, '']);
            vm.filters = { education: '', experience: 'fresh', salary: '', nature: '' };
            vm.clearFilter();
            flowCheck('空列表里的“看全部岗位”把四项筛选也清掉', [vm.filters, vm.keyword, vm.city], [{ education: '', experience: '', salary: '', nature: '' }, '', '']);
            vm.openFilter();
            vm.pickFilter('salary', 'lt10');
            vm.closeFilter();
            flowCheck('点遮罩关掉小窗：选择不生效', [vm.showFilter, vm.filters.salary], [false, '']);

            globalThis.__stub = {
                get: (url, params) => { asked.push(['get', url, params]); return Promise.resolve({ items: [], aiMeta: MODEL_NOTE, recall: {}, generatedAt: Date.now(), cached: false }); },
                getSilent: () => new Promise(() => {}),
                loadAiStatus: () => Promise.resolve(AI_UP)
            };
            const rec = pageVm(component, { tab: 'rec', recs: [{ ...job, jobId: 1 }], recCached: true, recGeneratedAt: Date.now() - 10 * 60000 });
            flowCheck('从缓存里拿的推荐显示“10 分钟前生成”', rec.recAgeText, '10 分钟前生成');
            rec.refreshRec();
            await drain();
            flowCheck('换一批：带上 refresh 重新取，拿到的是刚生成的', [asked[asked.length - 1], rec.recCached, rec.recAgeText, rec.recRefreshing],
                [['get', '/biz/jobs/recommend', { refresh: 1 }], false, '', false]);
            await rec.loadAiStatus();
            flowCheck('首页取到大模型状态：胶囊上写模型名', [rec.aiStatus, rec.aiStatusRaw.configSource], [{ text: 'glm-5.2', level: 'model' }, 'file']);
            globalThis.__stub.loadAiStatus = () => Promise.resolve({ agentService: 'DOWN' });
            await rec.loadAiStatus();
            flowCheck('智能服务没在运行：胶囊如实写', rec.aiStatus, { text: '智能服务未运行', level: 'down' });
        } finally {
            delete globalThis.__stub;
        }
    }
    // HR 面试详情：点“复核这份评价”之后的几步
    {
        const component = await loadPage('pages/hr/interview-detail.vue');
        const asked = [];
        const answer = deferred();
        const review = { verdict: 'check', dropped: 0, summary: '有出入', aiMeta: { source: 'MODEL', model: 'glm-5.2' },
            issues: [{ type: 'resume_conflict', severity: 'high', where: '第 1 题', quote: 'a', against: 'b', advice: 'c' }] };
        let toast = '';
        globalThis.uni.showToast = (options) => { toast = options.title; };
        try {
            globalThis.__stub = {
                get: () => new Promise(() => {}),
                post: (url, body) => { asked.push(['post', url, body]); return answer.promise; }
            };
            const vm = pageVm(component, { id: 10, detail: { status: 'COMPLETED' }, evaluation: { overallScore: 78, source: 'MODEL' },
                review: { verdict: 'ok', issues: [], summary: '上一次的' } });
            vm.reviewEvaluation();
            flowCheck('点复核：上一次的结果先清掉，按钮进入“正在核对”', [vm.review, vm.reviewing, asked], [null, true, [['post', '/biz/evaluations/10/review', {}]]]);
            vm.reviewEvaluation();
            flowCheck('正在核对时再点不重复发', asked.length, 1);
            answer.resolve(review);
            await drain();
            flowCheck('复核结果回来：显示它，标题里写模型名', [vm.reviewing, vm.reviewHeadline, vm.reviewMeta.model, vm.reviewIssues.length], [false, '有 1 处建议核对', 'glm-5.2', 1]);
            vm.showEvaluation({ overallScore: 80, source: 'RULE' });
            flowCheck('换了一份评价：上一次的复核不再作数', vm.review, null);
            globalThis.__stub.post = () => Promise.reject(Object.assign(new Error('复核没有得出结果，请稍后重试'), { code: 502 }));
            vm.reviewEvaluation();
            await drain();
            flowCheck('复核失败：按钮恢复，把后端的话告诉 HR', [vm.reviewing, vm.review, toast], [false, null, '复核没有得出结果，请稍后重试']);
        } finally {
            delete globalThis.__stub;
            globalThis.uni.showToast = () => {};
        }
    }
    // 管理员首页：点胶囊展开接入详情、测试连接
    {
        const component = await loadPage('pages/admin/home.vue');
        const asked = [];
        const test = deferred();
        try {
            globalThis.__stub = {
                get: () => new Promise(() => {}), getSilent: () => new Promise(() => {}),
                post: (url, body) => { asked.push(['post', url, body]); return test.promise; },
                loadAiStatus: () => Promise.resolve(AI_UP)
            };
            const vm = pageVm(component, {});
            flowCheck('接入详情默认不展开', vm.showAiPanel, false);
            vm.toggleAiPanel();
            await drain();
            flowCheck('点胶囊：展开详情并重新取状态',
                [vm.showAiPanel, vm.aiStatus, vm.aiSourceText, vm.aiPartText(vm.aiStatusRaw.embedding)],
                [true, { text: 'glm-5.2', level: 'model' }, 'backend/secrets.env', 'embedding-3（open.bigmodel.cn）']);
            vm.testAi();
            flowCheck('测试连接：发一次测试请求', [vm.aiTesting, asked], [true, [['post', '/biz/ai/test', {}]]]);
            vm.testAi();
            flowCheck('进行中再点不重复发', asked.length, 1);
            test.resolve({ chat: { ok: true, latencyMs: 812, reply: '正常' }, embedding: { ok: true, latencyMs: 640, dimensions: 2048 } });
            await drain();
            flowCheck('测试结果回来：写成通没通、多久、回了什么',
                [vm.aiTesting, vm.aiProbeText(vm.aiTest.chat), vm.aiProbeText(vm.aiTest.embedding)], [false, '连通 · 812 ms · 回复“正常”', '连通 · 640 ms · 2048 维']);
            vm.toggleAiPanel();
            flowCheck('再点胶囊收起', vm.showAiPanel, false);
        } finally {
            delete globalThis.__stub;
        }
    }
    // 智能助手组件“点发送”之后的几步：问的话先出现、边生成边显示、回答落库后接上；失败时问的话放回输入框还是留着；
    // 关掉弹窗再打开接着等；打开时发现有一句还没回答也接着等
    {
        const component = await loadPage(ASSISTANT);
        // 计时器排进队列，想让它们走一步再走（和文字面试那段一样的做法）
        const timers = [];
        const saved = { setTimeout: globalThis.setTimeout, clearTimeout: globalThis.clearTimeout };
        globalThis.setTimeout = (fn) => { const timer = { fn, alive: true }; timers.push(timer); return timer; };
        globalThis.clearTimeout = (timer) => { if (timer) timer.alive = false; };
        const fire = async () => {
            const i = timers.findIndex((timer) => timer.alive);
            if (i >= 0) timers.splice(i, 1)[0].fn();
            await drain();
        };
        const alive = () => timers.filter((timer) => timer.alive).length;
        const answer = { conversation: { id: 7, title: '我投了哪些岗位', messageCount: 4 },
            message: { id: 4, role: 'ASSISTANT', content: '你投了 2 个岗位。', tool: 'my_applications', toolLabel: '我的投递', source: 'MODEL',
                aiMeta: { source: 'MODEL', model: 'glm-5.2', fallbackReason: null } } };
        // 一个已经有一问（还没答）的对话；每个用例各拿一份，免得互相改到
        const earlier = () => ({ conversation: { id: 7, title: '之前的问题', messageCount: 2 }, suggestions: [],
            messages: [{ id: 3, role: 'USER', content: '之前的问题' }] });
        // “/open”和“/conversations/{id}”读回的对话，由各段用例自己改
        let stored = earlier();
        const states = [];
        const asked = [];
        let toast = '';
        globalThis.uni.showToast = (options) => { toast = options.title; };
        try {
            const send = deferred();
            // 读对话（/open、/conversations/{id}）拿到的是 stored；流式进度按 states 一个一个给，用完就当“还在想”
            const getSilentView = (url) => {
                asked.push(['getSilent', url]);
                return Promise.resolve(url.endsWith('/stream') ? (states.shift() || { phase: 'thinking', partial: '' }) : stored);
            };
            globalThis.__stub = {
                getSilent: getSilentView,
                post: (url, body, opts) => { asked.push(['post', url, body, opts && opts.timeout]); return send.promise; },
                loadAiStatus: () => Promise.resolve(AI_UP)
            };
            const vm = pageVm(component, { loggedIn: true, open: true, ...earlier() });
            vm.input = '  我投了哪些岗位  ';
            vm.send();
            await drain();
            flowCheck('点发送：问的话立刻出现在右边，输入框清空，开始等回答', [vm.sending, vm.messages.length, vm.messages[1].content, vm.input, vm.canSend], [true, 2, '我投了哪些岗位', '', false]);
            flowCheck('发出的是去掉首尾空白的问话和对话编号，超时放宽到 150 秒', asked[0], ['post', '/biz/assistant/send', { conversationId: 7, content: '我投了哪些岗位' }, 150000]);
            vm.send('再问一句');
            flowCheck('等回答时再点发送不会重复发', asked.length, 1);
            await fire();
            flowCheck('开始取已经说出来的部分', asked[1], ['getSilent', '/biz/assistant/conversations/7/stream']);
            flowCheck('还没开口：气泡里是“正在想”', [vm.partial, vm.anchor], ['', 'as-bottom']);
            states.push({ phase: 'speaking', partial: '你投了' }, { phase: 'speaking', partial: '你投了 2 个' });
            await fire();
            flowCheck('开口后把已经说出来的部分放进气泡', vm.partial, '你投了');
            await fire();
            flowCheck('每取一次就多显示一些', vm.partial, '你投了 2 个');
            send.resolve(answer);
            await drain();
            await drain();
            flowCheck('回答落库后：接在问话后面，等待结束，不再轮询', [vm.messages.length, vm.messages[2].content, vm.conversation.title, vm.sending, vm.partial, alive()],
                [3, '你投了 2 个岗位。', '我投了哪些岗位', false, '', 0]);

            // 还没有对话：先把对话建好（流式进度按编号取），再发
            timers.length = 0;
            const created = deferred();
            const sent = deferred();
            globalThis.__stub.post = (url, body, opts) => { asked.push(['post', url, body]); return url.endsWith('/conversations') ? created.promise : sent.promise; };
            const fresh = pageVm(component, { loggedIn: true, open: true, suggestions: ['给我推荐一些岗位'] });
            fresh.ask(fresh.suggestions[0]);
            await drain();
            flowCheck('没有对话时点例句：先建对话', asked[asked.length - 1], ['post', '/biz/assistant/conversations', undefined]);
            flowCheck('对话还没建好：问的话先不显示', [fresh.messages.length, fresh.sending], [0, true]);
            created.resolve({ conversation: { id: 9, title: '', messageCount: 0 }, messages: [], suggestions: ['给我推荐一些岗位'] });
            await drain();
            flowCheck('对话建好后问的话才显示、才发出去', [asked[asked.length - 1], fresh.messages[0].content, fresh.conversation.id],
                [['post', '/biz/assistant/send', { conversationId: 9, content: '给我推荐一些岗位' }], '给我推荐一些岗位', 9]);
            sent.resolve({ conversation: { id: 9, title: '给我推荐一些岗位', messageCount: 2 }, message: { id: 11, role: 'ASSISTANT', content: '推荐这 3 个。', source: 'RULE',
                aiMeta: { source: 'RULE', model: null, fallbackReason: 'NOT_CONFIGURED' } } });
            await drain();
            await drain();
            flowCheck('新对话里的回答接上', [fresh.messages.length, fresh.messages[1].content, fresh.sending], [2, '推荐这 3 个。', false]);

            // 发送失败：先重新读一遍对话，看问的话存没存上
            timers.length = 0;
            globalThis.__stub.post = () => Promise.reject(Object.assign(new Error('上一句还在回答，请稍候再发'), { code: 429 }));
            const retry = pageVm(component, { loggedIn: true, open: true, ...earlier() });
            retry.input = '再问一句';
            retry.send();
            await drain();
            await drain();
            await drain();
            flowCheck('没发出去（后端拒了）：问的话撤回、放回输入框、等待结束', [retry.sending, retry.messages.length, retry.input, alive()], [false, 1, '再问一句', 0]);
            stored = { conversation: { id: 7, title: '之前的问题', messageCount: 3 }, suggestions: [],
                messages: [{ id: 3, role: 'USER', content: '之前的问题' }, { id: 12, role: 'USER', content: '再问一句' }] };
            globalThis.__stub.post = () => Promise.reject(new Error('请求超时，请稍后重试'));
            retry.send();
            await drain();
            await drain();
            await drain();
            flowCheck('超时了、但问的话已经存进对话：留着它，接着等回答', [retry.sending, retry.messages.length, retry.input, alive()], [true, 2, '', 1]);
            // 接着等的时候流式进度说“结束了”：重新读一次对话，回答已经存好了
            stored = { ...stored, messages: [...stored.messages, answer.message] };
            states.push({ phase: 'done', partial: '你投了 2 个岗位。' });
            await fire();
            await drain();
            await drain();
            flowCheck('接着等的那一句结束了：重读对话，回答接上、等待结束', [retry.sending, retry.messages.length, retry.messages[2].content, alive()], [false, 3, '你投了 2 个岗位。', 0]);

            // 等回答时关掉弹窗：不再轮询（回答照样会存进对话）；再打开接着取
            timers.length = 0;
            const waiting = deferred();
            stored = earlier();
            globalThis.__stub.post = () => waiting.promise;
            const popup = pageVm(component, { loggedIn: true, open: true, ...earlier() });
            popup.send('还在等的那句');
            await drain();
            popup.close();
            flowCheck('等回答时关掉弹窗：停止轮询，但这一句还在等', [popup.open, popup.sending, alive()], [false, true, 0]);
            popup.show();
            flowCheck('再打开：接着取这一句', [popup.open, alive()], [true, 1]);
            await fire();
            flowCheck('取的是这个对话的流式进度', asked[asked.length - 1], ['getSilent', '/biz/assistant/conversations/7/stream']);
            waiting.resolve(answer);
            await drain();
            await drain();
            flowCheck('关着弹窗时回答也照常接上', [popup.messages.length, popup.sending], [3, false]);

            // 打开时发现最后一句是用户的话、还没有回答（多半在别的页面上问的）：进入等待、开始取
            timers.length = 0;
            stored = { conversation: { id: 7, title: '别的页面上问的', messageCount: 1 }, suggestions: [],
                messages: [{ id: 21, role: 'USER', content: '别的页面上问的' }] };
            const other = pageVm(component, { loggedIn: true });
            other.show();
            await drain();
            await drain();
            flowCheck('打开时最后一句还没回答：读回对话、进入等待', [other.open, other.conversation.id, other.sending, other.aiStatus.text], [true, 7, true, 'glm-5.2']);
            other.pickConversation({ id: 8 });
            flowCheck('等回答时不能切换到别的对话', toast, '等这一句回答完再看别的对话');
            other.newConversation();
            flowCheck('等回答时不能开新对话', toast, '等这一句回答完再开新对话');

            // 历史对话：点开读取列表，点一条切过去；“新对话”换成一个空对话
            timers.length = 0;
            globalThis.__stub.getSilent = (url) => {
                asked.push(['getSilent', url]);
                if (url.endsWith('/conversations')) return Promise.resolve([{ id: 8, title: '旧对话', messageCount: 2, updatedAt: fresh }]);
                if (url.endsWith('/conversations/8')) {
                    return Promise.resolve({ conversation: { id: 8, title: '旧对话', messageCount: 2 }, suggestions: [],
                        messages: [{ id: 1, role: 'USER', content: '旧问题' }, { id: 2, role: 'ASSISTANT', content: '旧回答', source: 'MODEL' }] });
                }
                return Promise.resolve({ phase: 'none', partial: '' });
            };
            globalThis.__stub.post = () => Promise.resolve({ conversation: { id: 9, title: '', messageCount: 0 }, messages: [], suggestions: ['一', '二', '三', '四'] });
            const list = pageVm(component, { loggedIn: true, open: true });
            list.toggleHistory();
            await drain();
            flowCheck('点“历史”：读取会话列表', [list.showHistory, list.history.length, list.historyLoaded], [true, 1, true]);
            list.pickConversation(list.history[0]);
            await drain();
            flowCheck('点一条历史对话：切过去、退出列表、最后一句有回答所以不用等', [list.conversation.id, list.messages[1].content, list.showHistory, list.sending], [8, '旧回答', false, false]);
            list.newConversation();
            await drain();
            await drain();
            flowCheck('点“新对话”：换成一个空对话，例句回来', [list.conversation.id, list.messages.length, list.suggestions.length, list.anchor], [9, 0, 4, '']);
            const before = asked.length;
            list.newConversation();
            await drain();
            flowCheck('已经是一个空对话时再点“新对话”不重复建', asked.length - before, 0);
        } finally {
            Object.assign(globalThis, saved);
            delete globalThis.__stub;
            globalThis.uni.showToast = () => {};
        }
    }
    flowCaseCount = flow.length;
    for (const item of flow) {
        if (!item.ok) {
            failed++;
            console.log(`✗ 流程 ${item.name}：得到 ${JSON.stringify(item.actual)}，应为 ${JSON.stringify(item.expected)}`);
        } else {
            console.log(`✓ 流程 ${item.name}`);
        }
    }
} finally {
    rmSync(scratch, { recursive: true, force: true });
}
if (warnings.length) {
    console.log('\n渲染时的警告:');
    [...new Set(warnings)].forEach((warning) => console.log('    ' + warning));
}
console.log(failed ? `\n${failed} 个用例有问题` : `\n${cases.length + textCaseCount + logicCaseCount + flowCaseCount} 个用例全部通过`);
process.exit(failed ? 1 : 0);
