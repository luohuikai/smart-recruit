<template>
	<view class="page">
		<!-- 顶部：企业、消息、问候 -->
		<view class="hero-banner">
			<view class="hero-inner">
				<view class="hero-bar">
					<view class="hero-acts">
						<text class="hero-role">企业 HR</text>
						<!-- 大模型接入状态：连的是哪个模型，或者现在是本地规则；点一下看详情 -->
						<view class="ai-pill" :class="'ai-pill-' + aiStatus.level" @click="showAiStatus">
							<text class="ai-pill-text">{{ aiStatus.text }}</text>
						</view>
					</view>
					<view class="hero-acts">
						<view class="hero-pill" @click="go('/pages/common/messages')">
							<text class="pill-dot" v-if="unread"></text>🔔{{ unread ? unread + ' 条新消息' : '消息' }}
						</view>
						<view class="hero-logout" @click="logout">退出</view>
					</view>
				</view>
				<view class="row hero-user">
					<view class="hero-avatar">{{ avatarText(companyName || user.nickname || user.username) }}</view>
					<view class="hero-greet">
						<view class="hero-hello">{{ user.nickname || user.username }}，你好 👋</view>
						<view class="hero-sub">{{ companyName || '完善企业信息后，求职者能看到公司介绍' }} · 招聘工作台</view>
					</view>
				</view>
			</view>
		</view>

		<!-- 数据概览：数字从 0 滚上来 -->
		<view class="stat-grid" v-if="stats">
			<view class="stat-card stat-click" @click="go('/pages/hr/jobs')">
				<view class="stat-top"><view class="stat-icon si-blue">💼</view></view>
				<view class="stat-num num">{{ shown.publishedJobs || 0 }}</view>
				<view class="stat-label">招聘中岗位</view>
				<view class="stat-foot" v-if="stats.closedJobs">已关闭 {{ stats.closedJobs }}</view>
			</view>
			<view class="stat-card stat-click" @click="go('/pages/hr/applications')">
				<view class="stat-top"><view class="stat-icon si-green">📥</view></view>
				<view class="stat-num num">{{ shown.totalApplications || 0 }}</view>
				<view class="stat-label">收到投递</view>
				<view class="stat-foot">简历已自动解析并算出匹配分</view>
			</view>
			<view class="stat-card stat-click" @click="go('/pages/hr/interviews')">
				<view class="stat-top"><view class="stat-icon si-amber">🗓️</view></view>
				<view class="stat-num num">{{ shown.totalInterviews || 0 }}</view>
				<view class="stat-label">面试总数</view>
				<view class="stat-foot" v-if="stats.completedInterviews">已完成 {{ stats.completedInterviews }}</view>
			</view>
			<view class="stat-card stat-click" @click="go('/pages/hr/applications')">
				<view class="stat-top"><view class="stat-icon si-rose">🎉</view></view>
				<view class="stat-num num">{{ shown.offerCount || 0 }}</view>
				<view class="stat-label">已录用</view>
				<view class="stat-foot">录用率 {{ offerRate }}</view>
			</view>
			<view class="stat-card stat-click" @click="go('/pages/hr/talent-pool')">
				<view class="stat-top"><view class="stat-icon si-purple">👥</view></view>
				<view class="stat-num num">{{ shown.talentCount || 0 }}</view>
				<view class="stat-label">人才库</view>
				<view class="stat-foot">暂时没有合适岗位的候选人</view>
			</view>
			<view class="stat-card stat-click" @click="go('/pages/hr/interviews')">
				<view class="stat-top"><view class="stat-icon si-cyan">⏰</view></view>
				<view class="stat-num num">{{ shown.scheduledInterviews || 0 }}</view>
				<view class="stat-label">待参加面试</view>
				<view class="stat-foot">记得提前准备面试题</view>
			</view>
		</view>
		<view class="stat-grid" v-else>
			<view class="stat-card" v-for="i in 6" :key="i">
				<view class="skeleton" style="width: 34px; height: 34px; border-radius: 10px; margin-bottom: 12px"></view>
				<view class="skeleton" style="width: 60%; height: 26px; margin-bottom: 8px"></view>
				<view class="skeleton" style="width: 40%; height: 13px"></view>
			</view>
		</view>

		<view class="card">
			<view class="card-head">
				<view class="section-title"><text class="sec-bar"></text>快捷入口</view>
			</view>
			<view class="menu-grid">
				<view class="menu-item" v-for="m in menus" :key="m.url" @click="go(m.url)">
					<view class="menu-icon" :class="m.tint">{{ m.icon }}</view>{{ m.title }}
				</view>
			</view>
		</view>

		<!-- 招聘流程：每一步对应一个页面 -->
		<view class="card">
			<view class="card-head">
				<view class="section-title"><text class="sec-bar"></text>招聘流程</view>
				<text class="muted">点一步直达</text>
			</view>
			<view class="flow">
				<view class="flow-step" v-for="(f, i) in flow" :key="i" @click="go(f.url)">
					<view class="flow-no">{{ i + 1 }}</view>
					<view class="flow-title">{{ f.title }}</view>
					<view class="flow-desc">{{ f.desc }}</view>
				</view>
			</view>
		</view>
		<!-- 智能助手：右下角悬浮入口 -->
		<assistant />
	</view>
</template>

<script>
	import { get } from '../../utils/request.js'
	import { requireLogin, doLogout } from '../../utils/auth.js'
	import { aiStatusView, aiStatusDetail } from '../../utils/format.js'
	import { loadAiStatus } from '../../utils/ai-status.js'
	import { avatarText, countUp, stopCountUp } from '../../utils/ui.js'

	export default {
		data() {
			return {
				user: {},
				companyName: '',
				stats: null,
				// 统计卡片上正在滚动显示的数字
				shown: {},
				unread: 0,
				// 大模型接入状态：胶囊上写模型名 / 本地规则 / 智能服务未运行
				aiStatus: {
					text: '',
					level: ''
				},
				aiStatusRaw: null,
				menus: [
					{ title: '岗位管理', icon: '💼', tint: 'mi-blue', url: '/pages/hr/jobs' },
					{ title: '投递管理', icon: '📥', tint: 'mi-green', url: '/pages/hr/applications' },
					{ title: '面试管理', icon: '🗓️', tint: 'mi-amber', url: '/pages/hr/interviews' },
					{ title: '人才库', icon: '👥', tint: 'mi-purple', url: '/pages/hr/talent-pool' },
					{ title: '招聘统计', icon: '📊', tint: 'mi-cyan', url: '/pages/hr/stats' },
					{ title: '企业信息', icon: '🏢', tint: 'mi-rose', url: '/pages/hr/company' },
					{ title: '消息通知', icon: '🔔', tint: 'mi-blue', url: '/pages/common/messages' }
				],
				flow: [
					{ title: '发布岗位', desc: '写好职责和要求，可以让 AI 整理岗位介绍', url: '/pages/hr/jobs' },
					{ title: '查看投递', desc: '简历自动解析，并算出和岗位的匹配分', url: '/pages/hr/applications' },
					{ title: '预约面试', desc: '按岗位和简历出题，候选人可先做文字面试', url: '/pages/hr/interviews' },
					{ title: '面试评价', desc: '按问答记录逐条核对，给出多维度评分', url: '/pages/hr/interviews' },
					{ title: '人才库', desc: '暂时没有合适岗位的候选人先留在这里', url: '/pages/hr/talent-pool' }
				]
			}
		},
		computed: {
			offerRate() {
				if (!this.stats || !this.stats.totalApplications) return '—'
				return Math.round((this.stats.offerCount || 0) * 100 / this.stats.totalApplications) + '%'
			}
		},
		onShow() {
			const user = requireLogin('HR')
			if (!user) return
			this.user = user
			this.load()
			this.loadAiStatus()
		},
		onHide() {
			stopCountUp(this)
		},
		onUnload() {
			stopCountUp(this)
		},
		onPullDownRefresh() {
			const done = () => uni.stopPullDownRefresh()
			this.load().then(done, done)
		},
		methods: {
			avatarText,
			load() {
				get('/user/profile/company').then(c => {
					this.companyName = c.name || ''
				}).catch(() => {})
				get('/biz/notifications/unread-count').then(r => {
					this.unread = r.count || 0
				}).catch(() => {})
				return get('/biz/stats/hr/overview').then(data => {
					this.stats = data
					countUp(this, 'shown', {
						publishedJobs: data.publishedJobs,
						totalApplications: data.totalApplications,
						totalInterviews: data.totalInterviews,
						offerCount: data.offerCount,
						talentCount: data.talentCount,
						scheduledInterviews: data.scheduledInterviews
					})
				}).catch(() => {})
			},
			go(url) {
				uni.navigateTo({ url })
			},
			// 顶部的大模型状态胶囊：只看配置，不调用大模型
			loadAiStatus() {
				return loadAiStatus().then(status => {
					this.aiStatusRaw = status
					this.aiStatus = aiStatusView(status)
				})
			},
			showAiStatus() {
				uni.showModal({
					title: '大模型接入状态',
					content: aiStatusDetail(this.aiStatusRaw),
					showCancel: false
				})
			},
			logout() {
				uni.showModal({
					title: '退出登录',
					content: '确定退出当前账号吗？',
					success: (r) => {
						if (r.confirm) doLogout()
					}
				})
			}
		}
	}
</script>

<style>
	.flow {
		display: grid;
		grid-template-columns: repeat(2, 1fr);
		gap: 10px;
	}

	@media (min-width: 760px) {
		.flow {
			grid-template-columns: repeat(5, 1fr);
		}
	}

	.flow-step {
		position: relative;
		padding: 14px 14px 12px;
		border-radius: 14px;
		background: var(--fill);
		border: 1px solid rgba(15, 23, 42, 0.04);
		cursor: pointer;
		transition: all 0.2s var(--ease);
	}

	.flow-step:active {
		transform: scale(0.97);
	}

	@media (hover: hover) {
		.flow-step:hover {
			background: #fff;
			border-color: var(--brand-line);
			box-shadow: var(--shadow-md);
			transform: translateY(-2px);
		}
	}

	.flow-no {
		width: 24px;
		height: 24px;
		border-radius: 50%;
		background: var(--brand-gradient);
		color: #fff;
		font-size: 12px;
		font-weight: 800;
		display: flex;
		align-items: center;
		justify-content: center;
		margin-bottom: 8px;
	}

	.flow-title {
		font-size: 14px;
		font-weight: 700;
		color: var(--ink);
	}

	.flow-desc {
		font-size: 12px;
		color: var(--muted);
		margin-top: 4px;
		line-height: 1.6;
	}
</style>
