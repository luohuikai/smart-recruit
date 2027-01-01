<template>
	<view class="page">
		<view class="tabs">
			<view class="tab" v-for="t in tabs" :key="t.key" :class="{ active: filter === t.key }" @click="filter = t.key">
				{{ t.label }}<text class="tab-count" v-if="countOf(t.key)">{{ countOf(t.key) }}</text>
			</view>
		</view>

		<view class="stagger" v-if="shown.length">
			<view class="card app-card" v-for="item in shown" :key="item.id">
				<view class="app-head">
					<view class="avatar" :class="avatarTint(item.companyName)">{{ avatarText(item.companyName) }}</view>
					<view class="flex1 app-info">
						<view class="job-title">{{ item.jobTitle }}</view>
						<view class="app-sub">{{ subLine(item) }}</view>
					</view>
					<text class="tag tag-dot" :class="statusClass(item.status)">{{ appStatus(item.status) }}</text>
				</view>

				<!-- 进度：这份投递走到了哪一步 -->
				<view class="steps" v-if="item.status !== 'WITHDRAWN'">
					<view class="step" v-for="(label, i) in stepLabels" :key="i" :class="appSteps(item.status)[i]">
						<view class="step-dot"></view>{{ i === 3 ? lastStep(item.status) : label }}
					</view>
				</view>

				<view class="row wrap app-meta">
					<view v-if="item.matchScore != null" class="score-badge" :class="{ 'score-rule': item.matchSource !== 'MODEL' }">{{ matchText(item.matchSource, item.matchScore) }}</view>
					<view v-else-if="pending(item)" class="score-badge score-pending">匹配分计算中</view>
					<text class="muted">投递于 {{ fmt(item.createdAt) }}</text>
				</view>
				<view class="cover" v-if="item.coverLetter">“{{ item.coverLetter }}”</view>

				<!-- 处理过程：这份投递依次经过了哪些智能体（点了才加载） -->
				<view class="trace-entry">
					<text class="link" @click="toggleTrace(item.id)">{{ traces[item.id] ? '收起处理过程 ▴' : '查看处理过程 ▾' }}</text>
				</view>
				<view class="trace-box anim-in" v-if="traces[item.id]">
					<view class="muted trace-tip">这份投递依次经过下面几步，每一步的结果交给下一步使用</view>
					<view class="timeline">
						<view class="tl-item trace-step" v-for="(s, i) in traces[item.id].steps" :key="s.purpose">
							<view class="tl-dot" :class="!s.source ? 'tl-dot-none' : (s.source === 'MODEL' ? '' : 'tl-dot-rule')">{{ i + 1 }}</view>
							<view class="tl-head">
								<text class="tl-name">{{ s.name }}</text>
								<text v-if="s.source" class="tag" :class="s.source === 'MODEL' ? 'tag-green' : 'tag-gray'" style="margin: 0">{{ agentStepLabel(s) }}</text>
							</view>
							<!-- 求职者看到的是简版：上面已经说明“每一步的结果交给下一步”，不再逐条重复写读什么、交给谁 -->
							<view class="tl-output">{{ s.output }}</view>
							<view class="tl-meta">{{ agentStepMeta(s) }}</view>
						</view>
					</view>
				</view>

				<!-- 文字面试：按题逐个作答，问答记录直接留给面试评价 -->
				<view class="app-acts" v-if="canWithdraw(item.status)">
					<button class="btn btn-small btn-plain" @click="openAiInterview(item.id)">{{ chatEntryText(chats[item.id] && chats[item.id].status) }}</button>
					<text class="chat-progress">{{ chatProgressText(chats[item.id]) }}</text>
					<button class="btn btn-small btn-ghost" @click="withdraw(item.id)">撤回投递</button>
				</view>
			</view>
		</view>

		<view class="empty card" v-if="!shown.length && !loading">
			<view class="empty-ico">{{ filter === 'ALL' ? '📮' : '🗂️' }}</view>
			<view class="empty-title">{{ filter === 'ALL' ? '还没有投递记录' : '这个分类下暂时没有投递' }}</view>
			<view class="empty-desc">{{ filter === 'ALL' ? '去岗位列表看看，遇到合适的就投一份简历' : '换个分类看看' }}</view>
			<button class="btn btn-small btn-plain" v-if="filter !== 'ALL'" @click="filter = 'ALL'">看全部</button>
			<button class="btn btn-small" v-else @click="goHome">去逛岗位</button>
		</view>
		<!-- 智能助手：右下角悬浮入口 -->
		<assistant />
	</view>
</template>

<script>
	import { get, put } from '../../utils/request.js'
	import { requireLogin } from '../../utils/auth.js'
	import { salaryText, fmtTime, appStatusText, statusClass, matchScoreText, matchPending, chatEntryText, chatProgressText, agentStepLabel, agentStepMeta, appSteps, appLastStep, APP_STEP_LABELS } from '../../utils/format.js'
	import { avatarText, avatarTint } from '../../utils/ui.js'

	export default {
		data() {
			return {
				filter: 'ALL',
				tabs: [
					{ key: 'ALL', label: '全部' },
					{ key: 'ACTIVE', label: '进行中' },
					{ key: 'OFFER', label: '已录用' },
					{ key: 'ENDED', label: '已结束' }
				],
				stepLabels: APP_STEP_LABELS,
				list: [],
				// 每条投递的文字面试进度，键是投递 id
				chats: {},
				// 展开了“处理过程”的投递的智能体协作记录，键是投递 id
				traces: {},
				loading: false,
				pollTimer: null,
				visible: false
			}
		},
		computed: {
			// 状态筛选在本地做：接口一次就把全部投递给了
			shown() {
				if (this.filter === 'ALL') return this.list
				if (this.filter === 'ACTIVE') return this.list.filter(i => ['SUBMITTED', 'VIEWED', 'INTERVIEWING'].includes(i.status))
				if (this.filter === 'OFFER') return this.list.filter(i => i.status === 'OFFER')
				return this.list.filter(i => ['REJECTED', 'WITHDRAWN'].includes(i.status))
			}
		},
		onShow() {
			if (!requireLogin('SEEKER')) return
			this.visible = true
			this.load()
		},
		onHide() {
			this.visible = false
			this.stopPolling()
		},
		onUnload() {
			this.visible = false
			this.stopPolling()
		},
		onPullDownRefresh() {
			const done = () => uni.stopPullDownRefresh()
			this.load().then(done, done)
		},
		methods: {
			fmt: fmtTime,
			appStatus: appStatusText,
			statusClass,
			matchText: matchScoreText,
			pending: matchPending,
			chatEntryText,
			chatProgressText,
			agentStepLabel,
			agentStepMeta,
			appSteps,
			lastStep: appLastStep,
			avatarText,
			avatarTint,
			// 企业、城市、薪资依次排在一行，缺哪项就不写哪项
			subLine(item) {
				return [item.companyName, item.jobCity || '不限', salaryText(item.salaryMin, item.salaryMax)].filter(Boolean).join(' · ')
			},
			countOf(key) {
				if (key === 'ALL') return this.list.length
				if (key === 'ACTIVE') return this.list.filter(i => ['SUBMITTED', 'VIEWED', 'INTERVIEWING'].includes(i.status)).length
				if (key === 'OFFER') return this.list.filter(i => i.status === 'OFFER').length
				return this.list.filter(i => ['REJECTED', 'WITHDRAWN'].includes(i.status)).length
			},
			goHome() {
				uni.reLaunch({ url: '/pages/seeker/home' })
			},
			canWithdraw(s) {
				return ['SUBMITTED', 'VIEWED', 'INTERVIEWING'].includes(s)
			},
			// 协作记录是附加信息：点了才加载，拿不到就只是不显示
			toggleTrace(id) {
				if (this.traces[id]) {
					const rest = { ...this.traces }
					delete rest[id]
					this.traces = rest
					return
				}
				get('/biz/applications/' + id + '/agents').then(data => {
					this.traces = { ...this.traces, [id]: data }
				}).catch(() => {})
			},
			load() {
				this.loading = true
				this.loadChats()
				return get('/biz/applications/my').then(list => {
					this.loading = false
					this.list = list || []
					this.schedulePoll()
				}).catch(() => {
					this.loading = false
				})
			},
			// 文字面试的进度只是附加信息，拿不到不影响投递列表
			loadChats() {
				get('/biz/interviews/chat/summary').then(list => {
					const chats = {}
					;(list || []).forEach(item => {
						chats[item.applicationId] = item
					})
					this.chats = chats
				}).catch(() => {})
			},
			openAiInterview(id) {
				uni.navigateTo({ url: '/pages/seeker/ai-interview?id=' + id })
			},
			// 投递不再等匹配分，所以刚投的那条要自己刷新几次，分算出来才会显示。
			// 页面不在前台时不刷新；请求失败就停，免得后端不可用时一直弹错误提示
			schedulePoll() {
				this.stopPolling()
				if (!this.visible || !this.list.some(i => matchPending(i))) return
				this.pollTimer = setTimeout(() => {
					this.pollTimer = null
					this.load()
				}, 3000)
			},
			stopPolling() {
				if (this.pollTimer) {
					clearTimeout(this.pollTimer)
					this.pollTimer = null
				}
			},
			withdraw(id) {
				uni.showModal({
					title: '提示',
					content: '确定撤回该投递吗？撤回后 HR 将看到撤回状态。',
					success: (r) => {
						if (r.confirm) {
							put(`/biz/applications/${id}/withdraw`).then(() => {
								uni.showToast({ title: '已撤回', icon: 'none' })
								this.load()
							}).catch(() => {})
						}
					}
				})
			}
		}
	}
</script>

<style>
	.app-head {
		display: flex;
		align-items: center;
		gap: 12px;
	}

	.app-info {
		min-width: 0;
	}

	.app-head .tag {
		margin: 0 0 0 6px;
		flex-shrink: 0;
	}

	.app-sub {
		font-size: 12.5px;
		color: var(--ink-3);
		margin-top: 2px;
	}

	.app-meta {
		gap: 8px 12px;
		margin-top: 10px;
	}

	.app-meta .score-badge {
		margin-right: 0;
	}

	.cover {
		font-size: 12.5px;
		color: var(--ink-3);
		background: var(--fill);
		border-left: 3px solid var(--brand-line);
		border-radius: 0 10px 10px 0;
		padding: 7px 12px;
		margin-top: 10px;
		line-height: 1.7;
	}

	/* 处理过程 */
	.trace-entry {
		margin-top: 10px;
		font-size: 13px;
	}

	.trace-box {
		margin-top: 10px;
		background: var(--fill);
		border: 1px solid #eef1f6;
		border-radius: 14px;
		padding: 14px 14px 14px 16px;
	}

	.trace-tip {
		margin-bottom: 14px;
		line-height: 1.6;
	}

	.app-acts {
		display: flex;
		align-items: center;
		gap: 8px;
		margin-top: 12px;
		padding-top: 12px;
		border-top: 1px solid #f1f4f9;
	}

	.chat-progress {
		flex: 1;
		min-width: 0;
		font-size: 12px;
		color: var(--ink-3);
		line-height: 1.5;
	}
</style>
