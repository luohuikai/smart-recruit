<template>
	<view class="page" v-if="detail">
		<!-- 候选人信息 -->
		<view class="card">
			<view class="cand-head">
				<view class="avatar avatar-lg" :class="avatarTint(detail.realName || detail.seekerName)">{{ avatarText(detail.realName || detail.seekerName) }}</view>
				<view class="flex1">
					<view class="cand-name">{{ detail.realName || detail.seekerName }}</view>
					<view class="cand-job">应聘 {{ detail.jobTitle }}<text v-if="detail.companyName"> · {{ detail.companyName }}</text></view>
				</view>
				<text class="tag tag-dot" :class="statusClass(detail.status)">{{ appStatus(detail.status) }}</text>
			</view>
			<view class="kv-list">
				<view class="kv kv-click" @click="copyText(detail.seekerPhone)">
					<text class="kv-ico">📱</text><text class="flex1">{{ detail.seekerPhone || '未留手机' }}</text><text class="copy-act" v-if="detail.seekerPhone">复制</text>
				</view>
				<view class="kv kv-click" @click="copyText(detail.seekerEmail)">
					<text class="kv-ico">✉️</text><text class="flex1">{{ detail.seekerEmail || '未留邮箱' }}</text><text class="copy-act" v-if="detail.seekerEmail">复制</text>
				</view>
				<view class="kv"><text class="kv-ico">🎓</text><text class="flex1">{{ detail.education || '-' }} · {{ detail.school || '-' }} · {{ detail.major || '-' }}</text></view>
				<view class="kv"><text class="kv-ico">📍</text><text class="flex1">{{ detail.seekerCity || '-' }} · {{ detail.workYears || 0 }} 年经验</text></view>
			</view>
			<view class="row wrap skills">
				<text class="tag" v-for="s in skills(detail.seekerSkills)" :key="s">{{ s }}</text>
			</view>
			<view class="quote" v-if="detail.selfIntro">自我介绍：{{ detail.selfIntro }}</view>
			<view class="quote" v-if="detail.coverLetter">求职附言：{{ detail.coverLetter }}</view>
		</view>

		<!-- 处理这份投递 -->
		<view class="card">
			<view class="card-head">
				<view class="section-title"><text class="sec-bar"></text>处理这份投递</view>
			</view>
			<!-- 状态按钮按后端状态机显示：已结束的投递不能再改状态，避免点了才报错 -->
			<view class="acts">
				<button v-if="detail.status === 'SUBMITTED'" class="btn btn-small btn-plain act" @click="setStatus('VIEWED')">标记已查看</button>
				<button v-if="isActive" class="btn btn-small act" @click="setStatus('OFFER')">录用</button>
				<button v-if="isActive" class="btn btn-small btn-ghost act" :class="{ 'btn-on': showTalent }" @click="showTalent = !showTalent">加入人才库</button>
				<button v-if="isActive" class="btn btn-small btn-gray act" @click="setStatus('REJECTED')">不合适</button>
			</view>
			<view class="notice notice-gray" style="margin: 10px 0 0" v-if="!isActive">这份投递已结束（{{ appStatus(detail.status) }}），不能再修改状态</view>
			<view class="sub-form anim-in" v-if="showTalent">
				<input class="input" style="margin-bottom: 10px" v-model="talent.tags" placeholder="标签（如: Java,后端,3年经验）" />
				<input class="input" style="margin-bottom: 12px" v-model="talent.note" placeholder="备注（如: 基础扎实，沟通好）" />
				<button class="btn btn-small" :loading="savingTalent" @click="addTalent">确认加入人才库</button>
			</view>
		</view>

		<!-- 匹配分：标题写明是大模型算的还是本地规则算的 -->
		<view class="card card-tint" v-if="detail.matchScore != null">
			<view class="card-head">
				<view class="section-title"><text class="sec-bar"></text>{{ aiTitle(detail.matchSource, '匹配度') }}</view>
			</view>
			<view class="match-row">
				<view class="ring" :style="'background: conic-gradient(' + ringColor + ' ' + ring.score + '%, #e9edf5 0)'">
					<view class="ring-inner">
						<view class="ring-num num">{{ ring.score }}</view>
						<view class="ring-unit">匹配分</view>
					</view>
				</view>
				<view class="match-summary flex1">{{ detail.matchSummary || '这一步没有给出文字说明' }}</view>
			</view>
			<view class="parsed" v-if="parsed">
				<view class="parsed-title">简历解析出的档案</view>
				<view class="row wrap">
					<text class="tag tag-purple" v-if="parsed.name">👤 {{ parsed.name }}</text>
					<text class="tag" v-if="parsed.education">🎓 {{ parsed.education }}</text>
					<text class="tag" v-if="parsed.school">🏫 {{ parsed.school }}</text>
					<text class="tag" v-if="parsed.major">📚 {{ parsed.major }}</text>
					<text class="tag" v-if="parsed.workYears">⏳ {{ parsed.workYears }} 年经验</text>
				</view>
				<view class="row wrap" v-if="parsed.skills && parsed.skills.length">
					<text class="tag tag-green" v-for="s in parsed.skills" :key="s">{{ s }}</text>
				</view>
				<view class="muted" v-if="parsed.summary">{{ parsed.summary }}</view>
			</view>
		</view>
		<view class="notice" v-else-if="pending(detail)"><text class="notice-ico">⏳</text>匹配分计算中，稍后重新进入本页查看</view>

		<!-- 智能体协作记录：这份投递依次经过哪些智能体、每一步的来源和产出；上一步的结果是下一步的输入 -->
		<view class="card" v-if="trace">
			<view class="card-head">
				<view class="section-title"><text class="sec-bar"></text>智能体协作记录</view>
			</view>
			<view class="muted trace-tip">这份投递依次经过下面几步，每一步的结果交给下一步使用</view>
			<view class="timeline">
				<view class="tl-item agent-step" v-for="(s, i) in trace.steps" :key="s.purpose">
					<view class="tl-dot" :class="!s.source ? 'tl-dot-none' : (s.source === 'MODEL' ? '' : 'tl-dot-rule')">{{ i + 1 }}</view>
					<view class="tl-head">
						<text class="tl-name">{{ s.name }}</text>
						<text v-if="s.source" class="tag" :class="s.source === 'MODEL' ? 'tag-green' : 'tag-gray'" style="margin: 0">{{ agentStepLabel(s) }}</text>
					</view>
					<view class="tl-desc">{{ s.does }}</view>
					<view class="tl-output">{{ s.output }}</view>
					<view class="tl-hand"><text class="tl-hand-ico">↳</text><text class="flex1">{{ s.handsTo }}</text></view>
					<view class="tl-meta">{{ agentStepMeta(s) }}</view>
				</view>
			</view>
		</view>

		<!-- 简历原文：默认只显示开头，点一下展开 -->
		<view class="card">
			<view class="card-head">
				<view class="section-title"><text class="sec-bar"></text>简历内容</view>
				<view class="row gap-sm">
					<text class="tag tag-gray" style="margin: 0" v-if="detail.resumeFileName">{{ detail.resumeFileName }}</text>
					<text class="link" @click="showResume = !showResume">{{ showResume ? '收起' : '展开全部' }}</text>
				</view>
			</view>
			<view class="resume-wrap" :class="{ open: showResume }">
				<view class="pre-wrap resume-text">{{ detail.rawText || '暂无简历文本' }}</view>
			</view>
		</view>

		<!-- 预约面试 -->
		<view class="card" v-if="canSchedule">
			<view class="section-title"><text class="sec-bar"></text>预约面试</view>
			<view class="form-grid">
				<view class="field">
					<view class="label">面试日期</view>
					<picker mode="date" :value="iv.date" @change="e => iv.date = e.detail.value">
						<view class="input picker">{{ iv.date || '选择日期' }}<text class="picker-caret">▾</text></view>
					</picker>
				</view>
				<view class="field">
					<view class="label">面试时间</view>
					<picker mode="time" :value="iv.time" @change="e => iv.time = e.detail.value">
						<view class="input picker">{{ iv.time || '选择时间' }}<text class="picker-caret">▾</text></view>
					</picker>
				</view>
			</view>
			<view class="label">面试方式</view>
			<view class="opt-group">
				<view class="opt-btn" :class="{ active: iv.type === 'ONLINE' }" @click="iv.type = 'ONLINE'">💻 线上面试</view>
				<view class="opt-btn" :class="{ active: iv.type === 'OFFLINE' }" @click="iv.type = 'OFFLINE'">🏢 线下面试</view>
			</view>
			<view class="label" style="margin-top: 12px">{{ iv.type === 'ONLINE' ? '会议链接 / 会议号' : '面试地址' }}</view>
			<input class="input" v-model="iv.location" :placeholder="iv.type === 'ONLINE' ? '如：腾讯会议 123-456-789' : '如：杭州市西湖区xx路xx号'" />
			<view class="label" style="margin-top: 12px">备注</view>
			<input class="input" v-model="iv.remark" placeholder="给候选人的备注（选填）" />
			<button class="btn" style="margin-top: 14px" :loading="scheduling" @click="schedule">确认预约并通知候选人</button>
		</view>

		<!-- 面试题：一批题来自同一次生成，来源以第一道为准 -->
		<view class="card">
			<view class="card-head">
				<view class="section-title"><text class="sec-bar"></text>{{ aiTitle(questionSource, '面试题') }}</view>
				<button class="btn btn-small" :loading="generating" @click="generateQuestions">生成面试题</button>
			</view>
			<view class="empty" v-if="!questions.length" style="padding: 14px 0 4px">
				<view class="empty-ico">❓</view>
				<view class="empty-desc">基于岗位与简历生成 5 道面试题，每道题带参考答案</view>
			</view>
			<view class="question" v-for="(q, i) in questions" :key="q.id">
				<view class="q-head">
					<text class="q-index">{{ i + 1 }}</text>
					<text class="q-content flex1">{{ q.content }}</text>
				</view>
				<text class="tag tag-gray">{{ q.category }}</text>
				<view class="q-answer" v-if="q.referenceAnswer"><text class="q-answer-label">参考</text>{{ q.referenceAnswer }}</view>
			</view>
		</view>

		<!-- 文字面试记录：候选人和面试官的一问一答，默认收起 -->
		<view class="card">
			<view class="card-head">
				<view class="section-title"><text class="sec-bar"></text>{{ aiTitle(chat ? chat.source : '', '文字面试记录') }}</view>
				<button v-if="hasChat" class="btn btn-small btn-plain" @click="showChat = !showChat">{{ showChat ? '收起' : '展开' }}</button>
			</view>
			<view class="empty" v-if="!hasChat" style="padding: 14px 0 4px">
				<view class="empty-ico">💬</view>
				<view class="empty-desc">候选人还没有进行文字面试</view>
			</view>
			<view v-else>
				<view class="chat-summary">{{ chatProgressText(chat) }}，共发言 {{ chat.turns }} 次（第 {{ chat.sessionNo }} 轮）</view>
				<view class="chat-log anim-in" v-if="showChat">
					<!-- 这一句的来源和整轮不一样时才标出来，比如大模型主持的面试里混了一句模板话术 -->
					<view class="chat-line" v-for="m in chat.messages" :key="m.id" :class="{ mine: m.role === 'CANDIDATE' }">
						<view class="row wrap chat-meta">
							<text class="chat-who">{{ roleText(m.role) }}</text>
							<text v-if="m.role === 'INTERVIEWER'" class="tag tag-gray" style="margin: 0">{{ chatMeta(m) }}</text>
							<text v-if="m.source && m.source !== chat.source" class="tag tag-orange" style="margin: 0">{{ chatSourceText(m.source) }}</text>
						</view>
						<text class="pre-wrap chat-text">{{ m.content }}</text>
					</view>
				</view>
			</view>
		</view>
		<!-- 智能助手：右下角悬浮入口 -->
		<assistant />
	</view>
</template>

<script>
	import { get, post, put, AI_TIMEOUT } from '../../utils/request.js'
	import { requireLogin } from '../../utils/auth.js'
	import { safeParse, appStatusText, statusClass, skillList, aiTitle, matchPending, chatProgressText, chatMeta, chatSourceText, agentStepLabel, agentStepMeta } from '../../utils/format.js'
	import { avatarText, avatarTint, copyText, countUp, stopCountUp } from '../../utils/ui.js'

	export default {
		data() {
			return {
				id: null,
				detail: null,
				questions: [],
				generating: false,
				// 候选人的文字面试记录
				chat: null,
				// 这份投递的智能体协作记录
				trace: null,
				showChat: false,
				showResume: false,
				showTalent: false,
				talent: {
					tags: '',
					note: ''
				},
				savingTalent: false,
				// 环上的数字从 0 滚到匹配分
				ring: {
					score: 0
				},
				iv: {
					date: '',
					time: '',
					type: 'ONLINE',
					location: '',
					remark: ''
				},
				scheduling: false
			}
		},
		computed: {
			parsed() {
				return this.detail ? safeParse(this.detail.parsedJson) : null
			},
			ringColor() {
				const score = this.detail ? this.detail.matchScore : 0
				if (score >= 85) return '#10b981'
				if (score >= 70) return '#f59e0b'
				return '#ef4444'
			},
			canSchedule() {
				if (!this.detail) return false
				return !['REJECTED', 'WITHDRAWN', 'OFFER'].includes(this.detail.status)
			},
			// 尚未结束的投递才能录用 / 不合适
			isActive() {
				return !!this.detail && ['SUBMITTED', 'VIEWED', 'INTERVIEWING'].includes(this.detail.status)
			},
			questionSource() {
				return this.questions.length ? this.questions[0].source : ''
			},
			hasChat() {
				return !!(this.chat && this.chat.status !== 'NONE' && this.chat.messages && this.chat.messages.length)
			}
		},
		onLoad(options) {
			this.id = options.id
		},
		onShow() {
			if (!requireLogin('HR')) return
			this.loadDetail()
			this.loadQuestions()
			this.loadChat()
			this.loadTrace()
		},
		onUnload() {
			stopCountUp(this)
		},
		methods: {
			appStatus: appStatusText,
			statusClass,
			skills: skillList,
			aiTitle,
			pending: matchPending,
			chatProgressText,
			chatMeta,
			chatSourceText,
			agentStepLabel,
			agentStepMeta,
			avatarText,
			avatarTint,
			copyText,
			roleText(role) {
				return role === 'INTERVIEWER' ? '面试官' : role === 'CANDIDATE' ? '候选人' : '系统'
			},
			// 协作记录只是附加信息，拿不到不影响页面其余部分
			loadTrace() {
				get('/biz/applications/' + this.id + '/agents').then(data => {
					this.trace = data
				}).catch(() => {})
			},
			loadChat() {
				get('/biz/interviews/chat/records', {
					applicationId: this.id
				}).then(data => {
					this.chat = data
				}).catch(() => {})
			},
			loadDetail() {
				get('/biz/applications/detail/' + this.id).then(data => {
					this.detail = data
					if (data.matchScore != null) {
						this.ring.score = 0
						countUp(this, 'ring', { score: data.matchScore }, 900)
					}
				}).catch(() => {})
			},
			loadQuestions() {
				get('/biz/questions/list', {
					applicationId: this.id
				}).then(list => {
					this.questions = list || []
				}).catch(() => {})
			},
			setStatus(status) {
				const doIt = () => {
					put(`/biz/applications/${this.id}/status`, { status }).then(() => {
						uni.showToast({ title: '已更新状态', icon: 'none' })
						this.loadDetail()
					}).catch(() => {})
				}
				if (status === 'REJECTED' || status === 'OFFER') {
					uni.showModal({
						title: '确认操作',
						content: status === 'OFFER' ? '确定录用该候选人吗？' : '确定标记为不合适吗？',
						success: r => {
							if (r.confirm) doIt()
						}
					})
				} else {
					doIt()
				}
			},
			addTalent() {
				if (this.savingTalent) return
				this.savingTalent = true
				post('/biz/talents/add', {
					seekerId: this.detail.seekerId,
					resumeId: this.detail.resumeId,
					tags: this.talent.tags,
					note: this.talent.note
				}).then(() => {
					this.savingTalent = false
					this.showTalent = false
					uni.showToast({ title: '已加入人才库', icon: 'success' })
				}).catch(() => {
					this.savingTalent = false
				})
			},
			schedule() {
				if (!this.iv.date || !this.iv.time) {
					uni.showToast({ title: '请选择面试日期和时间', icon: 'none' })
					return
				}
				if (this.scheduling) return
				this.scheduling = true
				post('/biz/interviews', {
					applicationId: Number(this.id),
					interviewTime: `${this.iv.date}T${this.iv.time}:00`,
					type: this.iv.type,
					location: this.iv.location,
					remark: this.iv.remark
				}).then(() => {
					this.scheduling = false
					uni.showToast({ title: '面试已预约，已通知候选人', icon: 'none' })
					this.iv = { date: '', time: '', type: 'ONLINE', location: '', remark: '' }
					this.loadDetail()
				}).catch(() => {
					this.scheduling = false
				})
			},
			generateQuestions() {
				if (this.generating) return
				this.generating = true
				post('/biz/questions/generate', { applicationId: Number(this.id) }, { timeout: AI_TIMEOUT }).then(list => {
					this.generating = false
					this.questions = list || []
					uni.showToast({ title: '已生成面试题', icon: 'success' })
				}).catch(() => {
					this.generating = false
				})
			}
		}
	}
</script>

<style>
	.cand-head {
		display: flex;
		align-items: center;
		gap: 12px;
	}

	.cand-name {
		font-size: 18px;
		font-weight: 800;
		color: var(--ink);
	}

	.cand-job {
		font-size: 12.5px;
		color: var(--ink-3);
		margin-top: 2px;
	}

	.cand-head .tag {
		margin: 0 0 0 6px;
		flex-shrink: 0;
	}

	.kv-list {
		background: var(--fill);
		border-radius: 12px;
		padding: 4px 12px;
		margin-top: 14px;
	}

	.kv-list .kv {
		padding: 7px 0;
	}

	.kv-list .kv + .kv {
		border-top: 1px solid #eef1f6;
	}

	.kv-ico {
		width: 20px;
		flex-shrink: 0;
		text-align: center;
		margin-right: 4px;
	}

	.kv-click {
		cursor: pointer;
	}

	.skills {
		margin-top: 10px;
	}

	.quote {
		font-size: 12.5px;
		color: var(--ink-3);
		background: var(--fill);
		border-left: 3px solid var(--brand-line);
		border-radius: 0 10px 10px 0;
		padding: 7px 12px;
		margin-top: 8px;
		line-height: 1.7;
		white-space: pre-wrap;
	}

	/* 操作 */
	.acts {
		display: flex;
		flex-wrap: wrap;
		gap: 8px;
	}

	.acts .act {
		margin: 0;
	}

	.btn-on {
		background: var(--brand-soft);
		color: var(--brand);
		border-color: var(--brand);
	}

	/* 匹配 */
	.match-row {
		display: flex;
		align-items: center;
		gap: 14px;
	}

	.match-summary {
		font-size: 13px;
		color: var(--ink-2);
		line-height: 1.7;
	}

	.parsed {
		margin-top: 14px;
		padding-top: 12px;
		border-top: 1px dashed #dde3f5;
	}

	.parsed-title {
		font-size: 12px;
		font-weight: 700;
		color: var(--ink-3);
		letter-spacing: 1px;
		margin-bottom: 8px;
	}

	.trace-tip {
		margin: -4px 0 14px;
		line-height: 1.6;
	}

	/* 简历原文 */
	.resume-wrap {
		position: relative;
		max-height: 160px;
		overflow: hidden;
	}

	.resume-wrap.open {
		max-height: none;
	}

	.resume-wrap::after {
		content: '';
		position: absolute;
		left: 0;
		right: 0;
		bottom: 0;
		height: 48px;
		background: linear-gradient(rgba(255, 255, 255, 0), #fff);
		pointer-events: none;
	}

	.resume-wrap.open::after {
		display: none;
	}

	.resume-text {
		font-size: 12.5px;
		color: var(--ink-2);
		line-height: 1.8;
	}

	/* 面试题 */
	.question {
		background: var(--fill);
		border: 1px solid #eef1f6;
		border-radius: 12px;
		padding: 12px 14px;
		margin-bottom: 10px;
	}

	.question:last-child {
		margin-bottom: 0;
	}

	.q-head {
		display: flex;
		align-items: flex-start;
		gap: 10px;
		margin-bottom: 6px;
	}

	.q-index {
		flex-shrink: 0;
		width: 22px;
		height: 22px;
		border-radius: 50%;
		background: var(--brand-gradient);
		color: #fff;
		font-size: 12px;
		font-weight: 700;
		display: flex;
		align-items: center;
		justify-content: center;
		margin-top: 1px;
	}

	.q-content {
		font-size: 14px;
		font-weight: 600;
		color: var(--ink);
		line-height: 1.65;
	}

	.question .tag {
		margin: 0 0 8px;
	}

	.q-answer {
		font-size: 12.5px;
		color: var(--ink-3);
		background: #fff;
		border-radius: 8px;
		padding: 7px 10px;
		line-height: 1.7;
	}

	.q-answer-label {
		display: inline-block;
		font-size: 11px;
		font-weight: 700;
		color: var(--brand);
		background: var(--brand-soft);
		border-radius: 4px;
		padding: 0 6px;
		margin-right: 6px;
		vertical-align: 1px;
	}

	/* 文字面试记录 */
	.chat-summary {
		font-size: 12.5px;
		color: var(--ink-3);
		line-height: 1.6;
	}

	.chat-log {
		margin-top: 10px;
		background: var(--fill);
		border-radius: 12px;
		padding: 12px;
	}

	.chat-line {
		max-width: 86%;
		background: #fff;
		border: 1px solid #eef1f6;
		border-radius: 12px;
		border-top-left-radius: 4px;
		padding: 8px 12px;
		margin-bottom: 10px;
	}

	.chat-line.mine {
		margin-left: auto;
		background: var(--brand-soft);
		border-color: var(--brand-soft-2);
		border-radius: 12px;
		border-top-left-radius: 12px;
		border-top-right-radius: 4px;
	}

	.chat-line:last-child {
		margin-bottom: 0;
	}

	.chat-meta {
		gap: 4px 6px;
		margin-bottom: 2px;
	}

	.chat-who {
		font-size: 12px;
		font-weight: 700;
		color: var(--ink-3);
		margin-right: 4px;
	}

	.chat-line.mine .chat-who {
		color: var(--brand);
	}

	.chat-text {
		font-size: 13px;
		color: var(--ink);
		line-height: 1.7;
	}
</style>
