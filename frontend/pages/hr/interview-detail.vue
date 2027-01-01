<template>
	<view class="page" v-if="detail">
		<!-- 面试信息 -->
		<view class="card">
			<view class="cand-head">
				<view class="avatar avatar-lg" :class="avatarTint(detail.realName || detail.seekerName)">{{ avatarText(detail.realName || detail.seekerName) }}</view>
				<view class="flex1">
					<view class="cand-name">{{ detail.realName || detail.seekerName }}</view>
					<view class="cand-job">应聘 {{ detail.jobTitle }}<text v-if="detail.companyName"> · {{ detail.companyName }}</text></view>
				</view>
				<text class="tag tag-dot" :class="statusClass(detail.status)">{{ ivStatus(detail.status) }}</text>
			</view>
			<view class="kv-list">
				<view class="kv">
					<text class="kv-ico">🕒</text><text class="flex1">{{ fmt(detail.interviewTime) }}</text>
					<text class="tag tag-orange soon" v-if="isSoon(detail.interviewTime)">{{ whenText(detail.interviewTime) }}</text>
				</view>
				<view class="kv"><text class="kv-ico">{{ detail.type === 'OFFLINE' ? '🏢' : '💻' }}</text><text class="flex1">{{ detail.type === 'OFFLINE' ? '线下面试' : '线上面试' }}</text></view>
				<view class="kv kv-click" v-if="detail.location" @click="copyText(detail.location)">
					<text class="kv-ico">{{ detail.type === 'OFFLINE' ? '📍' : '🔗' }}</text><text class="flex1">{{ detail.location }}</text><text class="copy-act">复制</text>
				</view>
				<view class="kv" v-if="detail.remark"><text class="kv-ico">📝</text><text class="flex1">{{ detail.remark }}</text></view>
				<view class="kv"><text class="kv-ico">👤</text><text class="flex1">{{ detail.education || '-' }} · {{ detail.school || '-' }} · {{ detail.seekerPhone || '-' }}</text></view>
			</view>
			<view class="acts" v-if="detail.status === 'SCHEDULED'">
				<button class="btn btn-small act" @click="setStatus('COMPLETED')">标记已完成</button>
				<button class="btn btn-small btn-gray act" @click="setStatus('CANCELLED')">取消面试</button>
			</view>
			<view class="notice notice-success" style="margin: 12px 0 0" v-else-if="detail.status === 'COMPLETED'">
				<text class="notice-ico">✓</text>面试已完成，可以在下方生成面试评价
			</view>
		</view>

		<!-- 面试题：标题写明是大模型出的还是本地规则出的 -->
		<view class="card">
			<view class="card-head">
				<view class="section-title"><text class="sec-bar"></text>{{ aiTitle(questionSource, '面试题') }}</view>
				<button class="btn btn-small" :loading="generatingQ" @click="generateQuestions">生成面试题</button>
			</view>
			<view class="empty" v-if="!questions.length" style="padding: 14px 0 4px">
				<view class="empty-ico">❓</view>
				<view class="empty-desc">暂无面试题，点右边的按钮基于岗位与简历生成</view>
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

		<!-- 面试评价 -->
		<view class="card">
			<view class="section-title"><text class="sec-bar"></text>{{ aiTitle(evaluation ? evaluation.source : '', '面试评价') }}</view>
			<view class="label">面试问答 / 对话记录（粘贴面试记录，将给出多维度评价）</view>
			<textarea class="textarea" v-model="dialogue" placeholder="例如：问：请介绍你的项目经验。答：... 问：... 答：..." />
			<!-- 候选人在系统里做过文字面试时不用手抄，直接用那份记录 -->
			<view class="row" style="margin-bottom: 14px">
				<button v-if="hasTranscript" class="btn btn-small btn-plain" @click="fillTranscript">填入文字面试记录</button>
				<text class="muted" style="flex: 1; margin-left: 10px">{{ transcriptHint }}</text>
			</view>
			<button class="btn" :loading="evaluating" @click="generateEvaluation">生成面试评价</button>

			<view class="eval-box anim-in" v-if="evaluation">
				<view class="eval-top">
					<view class="ring" :style="'background: conic-gradient(' + evalColor + ' ' + ring.score + '%, #e9edf5 0)'">
						<view class="ring-inner">
							<view class="ring-num num">{{ ring.score }}</view>
							<view class="ring-unit">综合得分</view>
						</view>
					</view>
					<view class="flex1">
						<text class="tag" :class="suggestionClass(evaluation.suggestion)" style="font-size: 13px; padding: 4px 14px; margin: 0 0 8px">{{ evaluation.suggestion }}</text>
						<view class="muted pre-wrap eval-summary">{{ evaluation.summary }}</view>
						<view class="tiny" style="margin-top: 6px" v-if="evaluation.createdAt">评价时间: {{ fmt(evaluation.createdAt) }}</view>
					</view>
				</view>
				<!-- 评价怎么用：给面试官当辅助，不替面试官做决定；不管分数是大模型给的还是本地规则给的，这句话都在 -->
				<view class="notice notice-gray eval-hint">
					<text class="notice-ico">💡</text>这份评价只作辅助参考：分数和依据帮面试官更快找到该核实的地方，是否录用以面试官的判断为准
				</view>
				<!-- 四个维度的条依次长出来 -->
				<view class="dim" v-for="(val, key, i) in evaluation.dimensions" :key="key">
					<view class="dim-name">{{ key }}</view>
					<view class="bar-track"><view class="bar-fill grow" :style="{ width: val + '%', animationDelay: (i * 80) + 'ms' }"></view></view>
					<view class="dim-val num">{{ val }}</view>
				</view>
				<!-- 分是怎么来的：每个维度一句话依据，每道题一条核对结果 -->
				<view class="eval-reasons" v-if="reasonList.length">
					<view class="eval-reason" v-for="[key, text] in reasonList" :key="key">{{ key }}：{{ text }}</view>
				</view>
				<view class="eval-evidence" v-if="evidenceList.length">
					<view class="eval-evidence-title">逐条核对</view>
					<view class="evidence-item" v-for="item in evidenceList" :key="item.index">
						<view class="evidence-head">
							<text class="evidence-index">第 {{ item.index }} 条回答</text>
							<text class="tag" :class="relevanceClass(item.relevance)">{{ relevanceText(item.relevance) }}</text>
							<text class="tag tag-gray" v-for="flag in item.flags" :key="flag">{{ flagText(flag) }}</text>
						</view>
						<view class="evidence-comment" v-if="item.comment">{{ item.comment }}</view>
					</view>
				</view>
				<view class="eval-note muted" v-if="reasonList.length || evidenceList.length">{{ evalNote }}</view>
			</view>

			<!-- 面试复核：另一个智能体拿着这份评价去核对问答记录和简历，只提建议、不改分。HR 点一下才跑，要等几秒 -->
			<view class="review-box" v-if="evaluation">
				<view class="card-head">
					<view class="section-title"><text class="sec-bar"></text>面试复核</view>
					<button class="btn btn-small btn-plain" :loading="reviewing" :disabled="reviewing" @click="reviewEvaluation">
						{{ reviewing ? '复核员正在核对…' : '复核这份评价' }}</button>
				</view>
				<view class="muted tiny">对照这份评价和问答记录、候选人简历，看有没有对不上的地方。只是给 HR 的建议，不改分数、不落库。</view>
				<view class="review anim-in" v-if="review">
					<view class="review-head">
						<text class="tag" :class="review.verdict === 'check' ? 'tag-orange' : (review.verdict === 'unavailable' ? 'tag-gray' : 'tag-green')">{{ reviewHeadline }}</text>
						<text class="tiny muted" v-if="reviewMeta">{{ aiModelTitle(reviewMeta.source, '复核', reviewMeta) }}</text>
					</view>
					<view class="notice notice-gray" v-if="aiNote(reviewMeta)"><text class="notice-ico">ℹ️</text>{{ aiNote(reviewMeta) }}</view>
					<view class="pre-wrap review-summary" v-if="review.summary">{{ review.summary }}</view>
					<!-- 每条建议：严重程度、是哪一类问题、在哪，然后是两处原文对照和一句建议 -->
					<view class="review-issue" v-for="(issue, i) in reviewIssues" :key="i">
						<view class="review-issue-head">
							<text class="tag" :class="issue.severity === 'high' ? 'tag-red' : (issue.severity === 'low' ? 'tag-gray' : 'tag-orange')">{{ reviewSeverityText(issue.severity) }}</text>
							<text class="review-type">{{ reviewTypeText(issue.type) }}</text>
							<text class="tiny muted" v-if="issue.where">{{ issue.where }}</text>
						</view>
						<view class="review-quote" v-if="issue.quote"><text class="review-q-label">原文</text><text class="flex1">{{ issue.quote }}</text></view>
						<view class="review-quote" v-if="issue.against"><text class="review-q-label">对照</text><text class="flex1">{{ issue.against }}</text></view>
						<view class="review-advice" v-if="issue.advice">{{ issue.advice }}</view>
					</view>
					<view class="tiny muted" v-if="review.dropped">另有 {{ review.dropped }} 条意见引用的原文在记录里找不到，没有显示</view>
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
	import { fmtTime, ivStatusText, statusClass, aiTitle, aiModelTitle, aiNote, relevanceText, relevanceClass, flagText, whenText,
		reviewTypeText, reviewSeverityText } from '../../utils/format.js'
	import { avatarText, avatarTint, copyText, countUp, stopCountUp } from '../../utils/ui.js'

	export default {
		data() {
			return {
				id: null,
				detail: null,
				questions: [],
				generatingQ: false,
				evaluation: null,
				dialogue: '',
				// 这条投递的文字面试记录（整理成“问：…答：…”的文本）
				transcript: null,
				evaluating: false,
				// 环上的数字从 0 滚到总分
				ring: {
					score: 0
				},
				// 面试复核的结果：verdict / issues / summary / dropped / aiMeta；点了才去取，换了一份评价就清掉
				reviewing: false,
				review: null
			}
		},
		computed: {
			reviewMeta() {
				return (this.review && this.review.aiMeta) || null
			},
			reviewIssues() {
				return (this.review && Array.isArray(this.review.issues)) ? this.review.issues : []
			},
			reviewHeadline() {
				const review = this.review
				if (!review || review.verdict === 'unavailable') return '现在复核不了'
				return review.verdict === 'check' ? '有 ' + this.reviewIssues.length + ' 处建议核对' : '没有发现问题'
			},
			// 候选人做过文字面试时，评价可以直接用那份记录
			hasTranscript() {
				return !!this.transcript && this.transcript.status !== 'NONE'
			},
			transcriptHint() {
				const t = this.transcript
				if (!t || t.status === 'NONE') {
					return '候选人还没有进行文字面试，请粘贴问答记录'
				}
				return aiTitle(t.source, '文字面试') + '：第 ' + t.sessionNo + ' 轮，作答到第 ' + t.current + ' / ' + t.questionCount +
					' 题。文本框留空会直接用它生成评价，也可以填入后修改'
			},
			evalColor() {
				const s = this.evaluation ? this.evaluation.overallScore : 0
				if (s >= 85) return '#10b981'
				if (s >= 70) return '#f59e0b'
				return '#ef4444'
			},
			// 一批题来自同一次生成，来源以第一道为准
			questionSource() {
				return this.questions.length ? this.questions[0].source : ''
			},
			// 评价的依据：这次升级之前生成的评价没有这两项
			reasonList() {
				const reasons = (this.evaluation && this.evaluation.reasons) || {}
				return Object.keys(reasons).filter(key => reasons[key]).map(key => [key, reasons[key]])
			},
			evidenceList() {
				return (this.evaluation && this.evaluation.evidence) || []
			},
			evalNote() {
				const base = '总分 = 专业技能 × 35% + 岗位匹配 × 25% + 逻辑思维 × 25% + 沟通表达 × 15%'
				if (this.evaluation && this.evaluation.source === 'RULE') {
					return base + '。这是本地规则给的：只比较回答与题目、参考答案的用词重合度，换个说法就认不出来，仅供参考'
				}
				return base
			}
		},
		onLoad(options) {
			this.id = options.id
		},
		onShow() {
			if (!requireLogin('HR')) return
			this.loadDetail()
			this.loadEvaluation()
		},
		onUnload() {
			stopCountUp(this)
		},
		methods: {
			fmt: fmtTime,
			ivStatus: ivStatusText,
			statusClass,
			aiTitle,
			aiModelTitle,
			aiNote,
			relevanceText,
			relevanceClass,
			flagText,
			whenText,
			reviewTypeText,
			reviewSeverityText,
			avatarText,
			avatarTint,
			copyText,
			// 今天或明天的面试，在时间旁边标一下
			isSoon(t) {
				const text = whenText(t)
				return text.indexOf('今天') === 0 || text.indexOf('明天') === 0
			},
			suggestionClass(s) {
				if (s === '建议录用') return 'tag-green'
				if (s === '不建议录用') return 'tag-red'
				return 'tag-orange'
			},
			// 评价分数出来后，环上的数字从 0 滚到总分；换了一份评价，上一次的复核就不作数了
			showEvaluation(data) {
				this.evaluation = data
				this.review = null
				this.ring.score = 0
				if (data) countUp(this, 'ring', { score: data.overallScore || 0 }, 900)
			},
			// 复核这份评价：一次实时的大模型调用，大约几秒；结果当场显示，不落库
			reviewEvaluation() {
				if (this.reviewing) return
				this.reviewing = true
				this.review = null
				post(`/biz/evaluations/${this.id}/review`, {}, { timeout: AI_TIMEOUT }).then(data => {
					this.reviewing = false
					this.review = data || null
				}).catch(e => {
					this.reviewing = false
					uni.showToast({ title: e.message || '复核没有得出结果，请稍后重试', icon: 'none' })
				})
			},
			loadDetail() {
				get('/biz/interviews/detail/' + this.id).then(data => {
					this.detail = data
					this.loadQuestions(data.applicationId)
					this.loadTranscript(data.applicationId)
				}).catch(() => {})
			},
			loadTranscript(applicationId) {
				get('/biz/interviews/chat/transcript', {
					applicationId
				}).then(data => {
					this.transcript = data
				}).catch(() => {})
			},
			fillTranscript() {
				this.dialogue = this.transcript.text
			},
			loadQuestions(applicationId) {
				if (!applicationId) return
				get('/biz/questions/list', {
					applicationId
				}).then(list => {
					this.questions = list || []
				}).catch(() => {})
			},
			loadEvaluation() {
				get(`/biz/evaluations/by-interview/${this.id}`).then(data => {
					if (data) {
						this.showEvaluation(data)
						if (!this.dialogue) this.dialogue = ''
					}
				}).catch(() => {})
			},
			setStatus(status) {
				const doIt = () => {
					put(`/biz/interviews/${this.id}/status`, { status }).then(() => {
						uni.showToast({ title: '状态已更新', icon: 'none' })
						this.loadDetail()
					}).catch(() => {})
				}
				if (status === 'CANCELLED') {
					uni.showModal({
						title: '确认取消',
						content: '确定取消该面试吗？候选人将收到通知。',
						success: r => {
							if (r.confirm) doIt()
						}
					})
				} else {
					doIt()
				}
			},
			generateQuestions() {
				if (!this.detail || this.generatingQ) return
				this.generatingQ = true
				post('/biz/questions/generate', {
					applicationId: this.detail.applicationId
				}, { timeout: AI_TIMEOUT }).then(list => {
					this.generatingQ = false
					this.questions = list || []
					uni.showToast({ title: '已生成面试题', icon: 'success' })
				}).catch(() => {
					this.generatingQ = false
				})
			},
			generateEvaluation() {
				// 文本框没内容时后端会用候选人的文字面试记录；两样都没有才拦下来
				if (!this.dialogue.trim() && !this.hasTranscript) {
					uni.showToast({ title: '请先填写面试问答记录', icon: 'none' })
					return
				}
				if (this.evaluating) return
				this.evaluating = true
				post('/biz/evaluations/generate', {
					interviewId: Number(this.id),
					dialogue: this.dialogue
				}, { timeout: AI_TIMEOUT }).then(data => {
					this.evaluating = false
					this.showEvaluation(data)
					uni.showToast({ title: '评价已生成', icon: 'success' })
					this.loadDetail()
				}).catch(() => {
					this.evaluating = false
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

	.soon {
		margin: 0;
	}

	.acts {
		display: flex;
		flex-wrap: wrap;
		gap: 8px;
		margin-top: 14px;
	}

	.acts .act {
		margin: 0;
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

	/* 面试评价 */
	.eval-box {
		margin-top: 16px;
		background: linear-gradient(160deg, #f8f9ff, #f3f5ff);
		border: 1px solid #e6eaff;
		border-radius: 14px;
		padding: 18px 16px;
	}

	/* 面试复核：和评价区分开，用暖色底，提醒这是“建议核对”而不是另一份评分 */
	.review-box {
		margin-top: 18px;
		padding-top: 16px;
		border-top: 1px dashed var(--line);
	}

	.review {
		margin-top: 12px;
		background: #fffbeb;
		border: 1px solid #fde68a;
		border-radius: 14px;
		padding: 14px 14px 12px;
	}

	.review-head {
		display: flex;
		align-items: center;
		gap: 8px;
		margin-bottom: 8px;
	}

	.review-summary {
		font-size: 13px;
		color: var(--ink-2);
		line-height: 1.7;
		margin-bottom: 6px;
	}

	.review-issue {
		padding: 10px 0;
		border-top: 1px dashed #fde68a;
	}

	.review-issue-head {
		display: flex;
		align-items: center;
		flex-wrap: wrap;
		gap: 6px;
		margin-bottom: 6px;
	}

	.review-type {
		font-size: 13.5px;
		font-weight: 700;
		color: var(--ink);
	}

	/* 两处原文对照：左边小标签，右边逐字引用 */
	.review-quote {
		display: flex;
		align-items: flex-start;
		gap: 8px;
		font-size: 12.5px;
		line-height: 1.7;
		color: var(--ink-2);
		margin-top: 4px;
	}

	.review-q-label {
		flex-shrink: 0;
		font-size: 11px;
		color: var(--muted);
		background: #fff;
		border: 1px solid var(--line);
		border-radius: 4px;
		padding: 0 5px;
		line-height: 1.7;
		margin-top: 2px;
	}

	.review-advice {
		margin-top: 6px;
		font-size: 13px;
		color: #92400e;
	}

	.eval-top {
		display: flex;
		align-items: center;
		gap: 16px;
		margin-bottom: 8px;
	}

	.eval-summary {
		font-size: 12.5px;
		line-height: 1.7;
		color: var(--ink-2);
	}

	.dim {
		display: flex;
		align-items: center;
		margin-top: 12px;
	}

	.dim-name {
		width: 68px;
		flex-shrink: 0;
		font-size: 12.5px;
		color: var(--ink-3);
	}

	.dim-val {
		width: 30px;
		text-align: right;
		font-size: 13px;
		color: var(--ink);
	}

	.bar-fill.grow {
		transform-origin: left;
		animation: growX 0.6s var(--ease) backwards;
	}

	.eval-reasons {
		margin-top: 14px;
		padding-top: 12px;
		border-top: 1px dashed #dde3f5;
	}

	.eval-reason {
		font-size: 12px;
		color: var(--ink-2);
		line-height: 1.8;
	}

	.eval-evidence {
		margin-top: 12px;
	}

	.eval-evidence-title {
		font-size: 12.5px;
		font-weight: 700;
		color: var(--ink-2);
		margin-bottom: 4px;
	}

	.evidence-item {
		padding: 8px 10px;
		border-radius: 10px;
		background: rgba(255, 255, 255, 0.75);
		margin-top: 6px;
	}

	.evidence-head {
		display: flex;
		align-items: center;
		flex-wrap: wrap;
		gap: 6px;
	}

	.evidence-head .tag {
		margin: 0;
	}

	.evidence-index {
		font-size: 12.5px;
		color: var(--ink);
		font-weight: 600;
		margin-right: 2px;
	}

	.evidence-comment {
		margin-top: 4px;
		font-size: 12px;
		color: var(--ink-3);
		line-height: 1.6;
	}

	.eval-note {
		margin-top: 12px;
		font-size: 11.5px;
		line-height: 1.6;
	}

	.eval-hint {
		margin: 10px 0 4px;
		font-size: 12.5px;
		line-height: 1.6;
	}
</style>
