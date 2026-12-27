// 时间/金额/状态 等格式化工具

export function fmtTime(t) {
	if (!t) return ''
	return String(t).replace('T', ' ').substring(0, 16)
}

export function fmtDate(t) {
	if (!t) return ''
	return String(t).replace('T', ' ').substring(0, 10)
}

// “刚刚”“5 分钟前”“3 小时前”“2 天前”；超过 7 天或时间还没到的，直接写完整时间
export function agoText(t) {
	if (!t) return ''
	const time = new Date(String(t).replace(' ', 'T'))
	const diff = Date.now() - time.getTime()
	if (isNaN(diff) || diff < 0) return fmtTime(t)
	const minute = 60000
	if (diff < minute) return '刚刚'
	if (diff < 60 * minute) return Math.floor(diff / minute) + ' 分钟前'
	if (diff < 24 * 60 * minute) return Math.floor(diff / (60 * minute)) + ' 小时前'
	if (diff < 7 * 24 * 60 * minute) return Math.floor(diff / (24 * 60 * minute)) + ' 天前'
	return fmtDate(t)
}

// 面试时间的写法：“今天 14:00”“明天 10:30”“周三 09:00”，再远的写“12-28 14:00”
const WEEKDAYS = ['周日', '周一', '周二', '周三', '周四', '周五', '周六']

export function whenText(t) {
	if (!t) return ''
	const s = String(t).replace('T', ' ')
	const time = new Date(s.replace(' ', 'T'))
	if (isNaN(time.getTime())) return fmtTime(t)
	const pad = (n) => String(n).padStart(2, '0')
	const hm = pad(time.getHours()) + ':' + pad(time.getMinutes())
	const day = (d) => d.getFullYear() + '-' + pad(d.getMonth() + 1) + '-' + pad(d.getDate())
	const today = new Date()
	const tomorrow = new Date(today.getTime() + 24 * 3600 * 1000)
	if (day(time) === day(today)) return '今天 ' + hm
	if (day(time) === day(tomorrow)) return '明天 ' + hm
	const diffDays = Math.round((new Date(day(time)) - new Date(day(today))) / 86400000)
	if (diffDays > 0 && diffDays < 7) return WEEKDAYS[time.getDay()] + ' ' + hm
	return s.slice(5, 10) + ' ' + hm
}

export function salaryText(min, max) {
	if (!min && !max) return '薪资面议'
	return (min || 0) + '-' + (max || 0) + 'K'
}

export function safeParse(s) {
	if (!s) return null
	if (typeof s === 'object') return s
	try {
		return JSON.parse(s)
	} catch (e) {
		return null
	}
}

export function skillList(skills) {
	if (!skills) return []
	return String(skills).split(/[,，、;；]/).map(s => s.trim()).filter(s => s)
}

export const APP_STATUS = {
	SUBMITTED: '已投递',
	VIEWED: '已查看',
	INTERVIEWING: '面试中',
	OFFER: '已录用',
	REJECTED: '不合适',
	WITHDRAWN: '已撤回'
}

export const IV_STATUS = {
	SCHEDULED: '已预约',
	COMPLETED: '已完成',
	CANCELLED: '已取消'
}

export const JOB_STATUS = {
	DRAFT: '草稿',
	PUBLISHED: '招聘中',
	CLOSED: '已关闭'
}

export const ROLE_TEXT = {
	SEEKER: '求职者',
	HR: '企业HR',
	ADMIN: '管理员'
}

// AI 结果的来源。后端每个 AI 结果都带 source：
// MODEL = 大模型生成；RULE = 没配置 Key 或调用失败，由本地规则算出；没有标记的是旧数据，来源不明，不冒充 AI
export function aiLabel(source) {
	if (source === 'MODEL') return 'AI'
	if (source === 'RULE') return '规则'
	return ''
}

// 带来源的标题，如 aiTitle('RULE', '智能匹配') → “智能匹配（本地规则）”
export function aiTitle(source, name) {
	if (source === 'RULE') return name + '（本地规则）'
	if (source === 'MODEL') return 'AI ' + name
	return name
}

// 投递匹配分的完整文案：“AI 匹配度 86 分” / “规则匹配度 86 分” / “匹配度 86 分”
// 在这里拼好而不是在模板里拼，否则“规则”和“匹配度”之间会多出一个空格
export function matchScoreText(source, score) {
	const prefix = source === 'MODEL' ? 'AI ' : source === 'RULE' ? '规则' : ''
	return prefix + '匹配度 ' + score + ' 分'
}

// 规则结果旁的说明文字；大模型生成的结果返回空串。
// 降级的原因分得细一点：限流、超时过一会儿再试就好；没配 Key、返回的格式不对要找管理员
export function aiNote(meta) {
	if (!meta || meta.source !== 'RULE') return ''
	const reason = meta.fallbackReason
	if (reason === 'NOT_CONFIGURED') return '未配置大模型，以下内容由本地规则计算'
	if (reason === 'RATE_LIMITED') return '大模型被限流了，以下内容由本地规则计算，稍后再试会恢复'
	if (reason === 'TIMEOUT') return '大模型响应超时，以下内容由本地规则计算，稍后再试会恢复'
	if (reason === 'BAD_RESPONSE') return '大模型返回的内容格式不对，以下内容由本地规则计算'
	return '大模型调用失败，以下内容由本地规则计算'
}

// 这份结果实际用的模型名，如 glm-5.2；规则结果、旧数据没有模型名，返回空串
export function aiModelName(meta) {
	return meta && meta.source === 'MODEL' && meta.model ? String(meta.model) : ''
}

// 带来源和模型名的标题：“AI 面试评价 · glm-5.2”“面试评价（本地规则）”；没有模型名时只给带来源的标题
export function aiModelTitle(source, name, meta) {
	const title = aiTitle(source, name)
	const model = source === 'MODEL' ? aiModelName(meta) : ''
	return model ? title + ' · ' + model : title
}

// ============================================================
// 大模型接入状态（三个首页顶部的胶囊 + 点开后的详情）
// ============================================================

// 胶囊上写什么：连着大模型就写模型名；没配 Key 是“本地规则”；智能服务没在运行如实说。
// level 对应三种颜色的修饰类：model / rule / down
export function aiStatusView(status) {
	if (!status || status.agentService !== 'UP') return { text: '智能服务未运行', level: 'down' }
	const chat = status.chat || {}
	if (chat.configured && chat.model) return { text: chat.model, level: 'model' }
	return { text: '本地规则', level: 'rule' }
}

// 管理员详情里一行一个模型：“glm-5.2（open.bigmodel.cn）”；没配置就写未配置
export function aiPartText(part) {
	if (!part || !part.configured) return '未配置'
	return part.model + (part.provider ? '（' + part.provider + '）' : '')
}

// “测试连接”的结果：通没通、花了多久、模型回了什么（向量化模型是几维）
export function aiProbeText(probe) {
	if (!probe) return ''
	const time = (probe.latencyMs || 0) + ' ms'
	if (!probe.ok) return '连不上 · ' + time + (probe.error ? ' · ' + probe.error : '')
	if (probe.dimensions != null) return '连通 · ' + time + ' · ' + probe.dimensions + ' 维'
	return '连通 · ' + time + (probe.reply ? ' · 回复“' + probe.reply + '”' : '')
}

// 点胶囊弹出的详情：对话模型、向量化模型各连的哪一家、配置从哪来
export function aiStatusDetail(status) {
	if (!status || status.agentService !== 'UP') {
		return '智能服务（agent-service）没有在运行。推荐、匹配、面试评价等功能暂时拿不到结果，请启动后再试。'
	}
	const line = (name, part) => {
		if (!part || !part.configured) return name + '：未配置'
		return name + '：' + part.model + (part.provider ? '（' + part.provider + '）' : '')
	}
	const source = { file: 'backend/secrets.env', env: '环境变量' }[status.configSource]
	return [line('对话模型', status.chat), line('向量化模型', status.embedding),
		source ? '配置来自：' + source : ''].filter(Boolean).join('\n')
}

// 推荐结果是什么时候生成的：“5 分钟前生成”；刚生成的、或者拿不到时间的返回空串
export function generatedAgoText(generatedAt, cached) {
	if (!generatedAt || !cached) return ''
	const d = new Date(generatedAt)
	if (isNaN(d.getTime())) return ''
	const pad = n => String(n).padStart(2, '0')
	const text = d.getFullYear() + '-' + pad(d.getMonth() + 1) + '-' + pad(d.getDate()) + ' '
		+ pad(d.getHours()) + ':' + pad(d.getMinutes()) + ':' + pad(d.getSeconds())
	return agoText(text) + '生成'
}

// ============================================================
// 面试复核（只提建议，不改分）
// ============================================================
export const REVIEW_TYPES = {
	evaluation_mismatch: '评价与回答不符',
	score_inconsistent: '分数与点评矛盾',
	quote_not_found: '引用找不到出处',
	resume_conflict: '简历与回答矛盾',
	answer_conflict: '前后回答矛盾',
	other: '需要核对'
}

export function reviewTypeText(type) {
	return REVIEW_TYPES[type] || REVIEW_TYPES.other
}

export function reviewSeverityText(severity) {
	return { high: '重点', medium: '建议核对', low: '提示' }[severity] || '建议核对'
}

// 投递后匹配分由 agent-service 异步算出再回写，所以刚投递的那条会先没有分。
// 这些状态下的投递还在等分；已撤回、已拒绝的不算
const MATCH_PENDING_STATUS = ['SUBMITTED', 'VIEWED', 'INTERVIEWING', 'OFFER']
const MATCH_PENDING_MS = 10 * 60 * 1000

// 为 true 表示这条投递的分还没算出来。超过 10 分钟没有就当任务失败了，不再提示
export function matchPending(item) {
	if (!item || item.matchScore != null || !MATCH_PENDING_STATUS.includes(item.status)) return false
	const created = new Date(String(item.createdAt || '').replace(' ', 'T'))
	const elapsed = Date.now() - created.getTime()
	return !isNaN(elapsed) && elapsed >= -60000 && elapsed < MATCH_PENDING_MS
}

// AI 匹配分下面的一句“是否推荐投递”。分数只是参考，按区间给一句直白的建议；
// 返回 null 表示还没有分，不显示。level 对应页面上三种颜色的修饰类
export function matchAdvice(score) {
	if (score == null) return null
	if (score >= 75) return { level: 'yes', label: '推荐投递', text: '岗位要求和你的简历比较吻合，可以投' }
	if (score >= 60) return { level: 'maybe', label: '可以一试', text: '有几项要求还没对上，投递时可以在附言里说明相关经历' }
	return { level: 'no', label: '暂不推荐', text: '和岗位要求差距较大，先把简历里的相关经历补上再投' }
}

// ============================================================
// 文字面试：候选人和面试官一问一答，问答记录直接留给面试评价
// ============================================================
export const CHAT_STATUS = {
	ACTIVE: '进行中',
	FINISHED: '已结束'
}

// “我的投递”里进入文字面试的按钮
export function chatEntryText(status) {
	if (status === 'ACTIVE') return '继续面试'
	if (status === 'FINISHED') return '查看面试记录'
	return '开始面试'
}

// 文字面试的进度：“AI 文字面试 · 进行中，第 2 / 5 题”、“文字面试（本地规则）· 已结束，作答到第 5 / 5 题”、“未开始”。
// 来源取自这一轮里面试官的回复；只有开场白时还不知道是谁在主持，就不写
export function chatProgressText(chat) {
	if (!chat || !chat.status || chat.status === 'NONE') return '未开始'
	const head = aiTitle(chat.source, '文字面试') + ' · ' + (CHAT_STATUS[chat.status] || chat.status)
	if (!chat.questionCount) return head
	const reached = Math.min(chat.current || 0, chat.questionCount)
	return head + '，' + (chat.status === 'FINISHED' ? '作答到第 ' : '第 ') + reached + ' / ' + chat.questionCount + ' 题'
}

// 文字面试结束后有没有“完成面试”：点过之后这条投递会从“已投递 / 已查看”变成“面试中”，页面上就不用再点了
export function chatCompleted(applicationStatus) {
	return applicationStatus === 'INTERVIEWING' || applicationStatus === 'OFFER'
}

// 面试官一句话的标注：“第 2 题 · 追问”；结束语只写“结束”
export function chatMeta(m) {
	if (m.action === 'wrap_up') return '结束'
	const parts = []
	if (m.questionNo) parts.push('第 ' + m.questionNo + ' 题')
	if (m.action === 'probe') parts.push('追问')
	return parts.join(' · ')
}

// 这句话是大模型写的还是模板话术；开场白和系统消息没有来源，返回空串
export function chatSourceText(source) {
	if (source === 'MODEL') return 'AI 生成'
	if (source === 'RULE') return '模板话术'
	return ''
}

// ============================================================
// 面试评价的依据：每道题的核对结果。大模型和本地规则给出的是同一套取值
// ============================================================
export const EVIDENCE_RELEVANCE = {
	on_topic: '对题',
	partial: '部分对题',
	off_topic: '答非所问',
	unparsed: '无法核对'
}

export const EVIDENCE_FLAGS = {
	injection: '夹带指令',
	keyword_dump: '堆砌术语',
	refusal: '表示不会',
	vague: '空话套话',
	empty: '过短',
	short: '偏短'
}

export function relevanceText(relevance) {
	return EVIDENCE_RELEVANCE[relevance] || relevance || ''
}

export function relevanceClass(relevance) {
	if (relevance === 'on_topic') return 'tag-green'
	if (relevance === 'partial') return 'tag-orange'
	return 'tag-red'
}

export function flagText(flag) {
	return EVIDENCE_FLAGS[flag] || flag || ''
}

// 推荐是怎么筛出来的：“按你的技能方向（前端开发）从 47 个在招岗位里选出 10 个再排序”；没有说明时返回空串
export function recallText(recall) {
	if (!recall || !recall.total) return ''
	const directions = (recall.directions || []).filter(Boolean)
	const head = directions.length ? '按你的技能方向（' + directions.join('、') + '）' : '没有推断出技能方向，'
	return head + '从 ' + recall.total + ' 个在招岗位里选出 ' + recall.recalled + ' 个再排序'
}

// ============================================================
// 岗位介绍（职位亮点、关键词、“我们在找谁？”、关键职责）是谁整理的
// detailSource：MODEL 大模型整理；RULE 本地规则；HR 自己写的或改过的没有来源
// ============================================================
export function detailLabel(source) {
	if (source === 'MODEL') return 'AI 整理'
	if (source === 'RULE') return '本地规则整理'
	return ''
}

// 详情页上岗位介绍下面的一行说明
export function detailNote(source) {
	if (source === 'MODEL') return '由大模型根据岗位原文整理，完整的岗位职责和任职要求见下方原文'
	if (source === 'RULE') return '大模型不可用，这里只按句子拆分了岗位职责，完整内容见下方原文'
	return '由招聘方填写'
}

// HR 发布岗位时点了“AI 整理”之后的提示；还没点过时返回空串
export function detailDraftNote(meta) {
	if (!meta || !meta.source) return ''
	if (meta.source === 'MODEL') return '已由大模型整理，请逐条核对、修改后再保存；不改的话详情页会标“AI 整理”'
	return meta.fallbackReason === 'NOT_CONFIGURED'
		? '未配置大模型，只按句子拆分了岗位职责，其余几项请自己填写'
		: '大模型调用失败，只按句子拆分了岗位职责，其余几项请自己填写'
}

// ============================================================
// 智能体协作记录：一份投递依次经过哪几个智能体，每一步的来源、调用次数、耗时和用量
// ============================================================
// 来源标签只认 MODEL 和 RULE：别的值是旧数据，来源不明，不冒充大模型（和 aiLabel 一个口径）
export function agentStepLabel(step) {
	if (!step || step.source !== 'MODEL' && step.source !== 'RULE') return ''
	return step.source === 'RULE' ? '本地规则' : '大模型'
}

// 协作记录里一步的说明。runs 是调用次数：0 表示没有调用日志（导入的数据，或者还没进行到这一步）
export function agentStepMeta(step) {
	if (!step) return ''
	if (!step.runs) {
		return step.source ? '有结果，但没有逐次的调用记录' : '还没有进行到这一步'
	}
	const parts = ['调用 ' + step.runs + ' 次']
	if (step.ruleRuns) parts.push('其中 ' + step.ruleRuns + ' 次降级为本地规则')
	if (step.model) parts.push(step.model)
	if (step.latencyMs != null) parts.push(step.latencyMs < 1000 ? step.latencyMs + ' 毫秒' : (step.latencyMs / 1000).toFixed(1) + ' 秒')
	if (step.at) parts.push(step.at.slice(5, 16))
	return parts.join(' · ')
}

export function appStatusText(s) {
	return APP_STATUS[s] || s || ''
}

export function ivStatusText(s) {
	return IV_STATUS[s] || s || ''
}

export function jobStatusText(s) {
	return JOB_STATUS[s] || s || ''
}

export function statusClass(s) {
	switch (s) {
		case 'PUBLISHED':
		case 'OFFER':
		case 'COMPLETED':
			return 'tag-green'
		case 'INTERVIEWING':
		case 'SCHEDULED':
		case 'VIEWED':
			return 'tag-orange'
		case 'REJECTED':
		case 'CANCELLED':
		case 'CLOSED':
			return 'tag-red'
		case 'WITHDRAWN':
		case 'DRAFT':
			return 'tag-gray'
		default:
			return ''
	}
}

// ============================================================
// 投递进度条：已投递 → 已查看 → 面试中 → 结果
// ============================================================
export const APP_STEP_LABELS = ['已投递', '已查看', '面试中', '结果']

// 四个点各自的状态，对应 App.vue 里 .step 的修饰类：done 走过了，current 停在这里，空串是还没到
export function appSteps(status) {
	const steps = ['', '', '', '']
	switch (status) {
		case 'SUBMITTED':
			steps[0] = 'current'
			break
		case 'VIEWED':
			steps[0] = 'done'
			steps[1] = 'current'
			break
		case 'INTERVIEWING':
			steps[0] = 'done'
			steps[1] = 'done'
			steps[2] = 'current'
			break
		case 'OFFER':
			steps[0] = 'done'
			steps[1] = 'done'
			steps[2] = 'done'
			steps[3] = 'done good'
			break
		case 'REJECTED':
			steps[0] = 'done'
			steps[1] = 'done'
			steps[2] = 'done'
			steps[3] = 'done bad'
			break
		case 'WITHDRAWN':
			steps[0] = 'current'
			break
	}
	return steps
}

// 最后一个点的文字：有结果时写明是哪种结果
export function appLastStep(status) {
	if (status === 'OFFER') return '已录用'
	if (status === 'REJECTED') return '不合适'
	return '结果'
}
