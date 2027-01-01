<template>
	<view class="page">
		<!-- 顶部：身份、消息、问候 -->
		<view class="hero-banner">
			<view class="hero-inner">
				<view class="hero-bar">
					<view class="hero-acts">
						<text class="hero-role">管理员</text>
						<!-- 大模型接入状态：点一下展开下面的详情，可以测试连接 -->
						<view class="ai-pill" :class="'ai-pill-' + aiStatus.level" @click="toggleAiPanel">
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
					<view class="hero-avatar">🛡️</view>
					<view class="hero-greet">
						<view class="hero-hello">{{ user.nickname || user.username }}，你好 👋</view>
						<view class="hero-sub">智能招聘平台 · 系统维护与数据监管</view>
					</view>
				</view>
			</view>
		</view>

		<!-- 大模型接入详情：点顶部胶囊展开。在这里可以真的连一次模型，看通不通、要多久 -->
		<view class="card" v-if="showAiPanel">
			<view class="card-head">
				<view class="section-title"><text class="sec-bar"></text>大模型接入</view>
				<text class="link tiny" @click="showAiPanel = false">收起</text>
			</view>
			<view class="notice notice-warn" style="margin-bottom: 10px" v-if="aiStatus.level === 'down'">
				<text class="notice-ico">⚠️</text>智能服务（agent-service）没有在运行。推荐、匹配、评价等功能暂时拿不到结果，请先启动它。
			</view>
			<view class="ai-row"><text class="ai-k">对话模型</text><text class="ai-v">{{ aiPartText(aiStatusRaw && aiStatusRaw.chat) }}</text></view>
			<view class="ai-row"><text class="ai-k">向量化模型</text><text class="ai-v">{{ aiPartText(aiStatusRaw && aiStatusRaw.embedding) }}</text></view>
			<view class="ai-row"><text class="ai-k">配置来源</text><text class="ai-v">{{ aiSourceText }}</text></view>
			<view class="row ai-actions">
				<button class="btn btn-small btn-plain" :loading="aiTesting" :disabled="aiTesting" @click="testAi">{{ aiTesting ? '正在连接…' : '测试连接' }}</button>
				<text class="tiny flex1">各发一句很短的话给对话模型和向量化模型，几乎不花额度</text>
			</view>
			<!-- 上次测试的结果：通没通、花了多久、回了什么 -->
			<view class="ai-test" v-if="aiTest">
				<view class="ai-row"><text class="ai-k">对话模型</text>
					<text class="ai-v" :class="aiTest.chat && aiTest.chat.ok ? 'ai-ok' : 'ai-bad'">{{ aiProbeText(aiTest.chat) }}</text></view>
				<view class="ai-row"><text class="ai-k">向量化模型</text>
					<text class="ai-v" :class="aiTest.embedding && aiTest.embedding.ok ? 'ai-ok' : 'ai-bad'">{{ aiProbeText(aiTest.embedding) }}</text></view>
			</view>
		</view>

		<view class="card">
			<view class="card-head">
				<view class="section-title"><text class="sec-bar"></text>监管入口</view>
			</view>
			<view class="menu-grid admin-menu">
				<view class="menu-item" v-for="m in menus" :key="m.url" @click="go(m.url)">
					<view class="menu-icon" :class="m.tint">{{ m.icon }}</view>{{ m.title }}
				</view>
			</view>
		</view>

			<!-- 平台数据：数字从 0 滚上来；每张卡片都能点进去看明细 -->
			<view class="stat-grid" v-if="stats">
				<view class="stat-card stat-click" @click="go('/pages/admin/users')">
					<view class="stat-top"><view class="stat-icon si-blue">👥</view></view>
					<view class="stat-num num">{{ shown.totalUsers || 0 }}</view>
					<view class="stat-label">用户总数</view>
					<view class="stat-foot">求职者 {{ stats.seekerCount || 0 }} · HR {{ stats.hrCount || 0 }}</view>
				</view>
				<view class="stat-card stat-click" @click="go('/pages/admin/companies')">
					<view class="stat-top"><view class="stat-icon si-purple">🏢</view></view>
					<view class="stat-num num">{{ shown.companyCount || 0 }}</view>
					<view class="stat-label">入驻企业</view>
					<view class="stat-foot">平均每家 {{ jobsPerCompany }} 个岗位</view>
				</view>
				<view class="stat-card stat-click" @click="go('/pages/admin/jobs')">
					<view class="stat-top"><view class="stat-icon si-amber">💼</view></view>
					<view class="stat-num num">{{ shown.totalJobs || 0 }}</view>
					<view class="stat-label">岗位总数</view>
					<view class="stat-foot">在招 {{ stats.publishedJobs || 0 }} · 平均每岗 {{ appsPerJob }} 份投递</view>
				</view>
				<view class="stat-card stat-click" @click="go('/pages/admin/applications')">
					<view class="stat-top"><view class="stat-icon si-green">📮</view></view>
					<view class="stat-num num">{{ shown.totalApplications || 0 }}</view>
					<view class="stat-label">平台投递总数<text class="stat-more">明细 ›</text></view>
					<view class="stat-foot">近 7 日 {{ trendTotal }} 份</view>
				</view>
				<view class="stat-card stat-click" @click="go('/pages/admin/interviews')">
					<view class="stat-top"><view class="stat-icon si-cyan">🗓️</view></view>
					<view class="stat-num num">{{ shown.totalInterviews || 0 }}</view>
					<view class="stat-label">平台面试总数<text class="stat-more">明细 ›</text></view>
					<view class="stat-foot">每百份投递约 {{ interviewsPerHundred }} 场</view>
				</view>
				<view class="stat-card stat-click" @click="go('/pages/admin/talents')">
					<view class="stat-top"><view class="stat-icon si-rose">⭐</view></view>
					<view class="stat-num num">{{ shown.totalTalents || 0 }}</view>
					<view class="stat-label">人才库记录总数<text class="stat-more">明细 ›</text></view>
					<view class="stat-foot">各企业 HR 收藏的候选人</view>
				</view>
			</view>
		<view class="stat-grid" v-else>
			<view class="stat-card" v-for="i in 6" :key="i">
				<view class="skeleton" style="width: 34px; height: 34px; border-radius: 10px; margin-bottom: 12px"></view>
				<view class="skeleton" style="width: 60%; height: 26px; margin-bottom: 8px"></view>
				<view class="skeleton" style="width: 40%; height: 13px"></view>
			</view>
		</view>

		<view class="dash-row" v-if="stats">
			<view class="card dash-col">
				<view class="card-head">
					<view class="section-title"><text class="sec-bar"></text>近 7 日平台投递趋势</view>
					<text class="tiny">最多的一天 {{ maxTrend }} 份</text>
				</view>
				<view class="trend">
					<view class="trend-col" v-for="(t, i) in stats.applicationTrend" :key="t.label">
						<view class="trend-cnt num">{{ t.cnt }}</view>
						<view class="trend-bar-wrap">
							<view class="trend-bar" :class="{ hot: t.cnt === maxTrend && t.cnt > 0 }"
								:style="{ height: barHeight(t.cnt) + 'px', animationDelay: (i * 60) + 'ms' }"></view>
						</view>
						<view class="trend-label">{{ t.label }}</view>
					</view>
				</view>
				<view class="empty" v-if="!stats.applicationTrend || !stats.applicationTrend.length">暂无数据</view>
			</view>
			<view class="card dash-col">
				<view class="section-title"><text class="sec-bar"></text>投递状态分布</view>
				<view class="dist-row" v-for="(d, i) in stats.applicationStatusDist" :key="d.status">
					<view class="dist-name">
						<text class="dist-dot" :style="{ background: statusColor(d.status) }"></text>{{ appStatus(d.status) }}
					</view>
					<view class="bar-track">
						<view class="bar-fill" :style="{ width: pct(d.cnt, maxDist) + '%', background: statusColor(d.status), animationDelay: (i * 70) + 'ms' }"></view>
					</view>
					<view class="dist-val num">{{ d.cnt }}</view>
				</view>
				<view class="empty" v-if="!stats.applicationStatusDist || !stats.applicationStatusDist.length">暂无投递数据</view>
			</view>
		</view>
		<!-- 智能助手：右下角悬浮入口 -->
		<assistant />
	</view>
</template>

<script>
	import { get, post, AI_TIMEOUT } from '../../utils/request.js'
	import { requireLogin, doLogout } from '../../utils/auth.js'
	import { appStatusText, aiStatusView, aiPartText, aiProbeText } from '../../utils/format.js'
	import { loadAiStatus } from '../../utils/ai-status.js'
	import { countUp, stopCountUp } from '../../utils/ui.js'

	export default {
		data() {
				return {
				user: {},
				stats: null,
				// 未读消息数，和求职者、HR 的首页一样显示在“消息”上
				unread: 0,
				// 大模型接入状态：胶囊上写模型名 / 本地规则 / 智能服务未运行；点开有详情和“测试连接”
				aiStatus: {
					text: '',
					level: ''
				},
				aiStatusRaw: null,
				showAiPanel: false,
				aiTesting: false,
				aiTest: null,
				// 统计卡片上正在滚动显示的数字
				shown: {},
				menus: [
					{ title: '用户管理', icon: '👥', tint: 'mi-blue', url: '/pages/admin/users' },
					{ title: '岗位监管', icon: '💼', tint: 'mi-amber', url: '/pages/admin/jobs' },
					{ title: '企业列表', icon: '🏢', tint: 'mi-purple', url: '/pages/admin/companies' },
					{ title: '消息通知', icon: '🔔', tint: 'mi-rose', url: '/pages/common/messages' }
				]
			}
		},
		computed: {
			maxTrend() {
				const list = this.stats && this.stats.applicationTrend ? this.stats.applicationTrend : []
				return Math.max(0, ...list.map(t => t.cnt || 0))
			},
			trendTotal() {
				const list = this.stats && this.stats.applicationTrend ? this.stats.applicationTrend : []
				return list.reduce((sum, t) => sum + (t.cnt || 0), 0)
			},
			maxDist() {
				const list = this.stats && this.stats.applicationStatusDist ? this.stats.applicationStatusDist : []
				return Math.max(1, ...list.map(d => d.cnt || 0))
			},
			jobsPerCompany() {
				if (!this.stats || !this.stats.companyCount) return 0
				return Math.round((this.stats.totalJobs || 0) / this.stats.companyCount)
			},
			appsPerJob() {
				if (!this.stats || !this.stats.totalJobs) return 0
				return ((this.stats.totalApplications || 0) / this.stats.totalJobs).toFixed(1)
			},
			// 面试总数下面放的是面试数占投递数的比例：面试是投递之后才发生的，拿投递当分母才说得通
			interviewsPerHundred() {
				if (!this.stats || !this.stats.totalApplications) return 0
				return Math.round((this.stats.totalInterviews || 0) * 100 / this.stats.totalApplications)
			},
			// 配置是从 secrets.env 读的还是从环境变量读的
			aiSourceText() {
				const source = this.aiStatusRaw && this.aiStatusRaw.configSource
				return { file: 'backend/secrets.env', env: '环境变量' }[source] || '未读取到任何配置'
			}
		},
		onShow() {
			const user = requireLogin('ADMIN')
			if (!user) return
			this.user = user
			this.loadUnread()
			this.loadAiStatus()
			get('/biz/stats/admin/overview').then(data => {
				this.stats = data
				countUp(this, 'shown', {
					totalUsers: data.totalUsers,
					companyCount: data.companyCount,
					totalJobs: data.totalJobs,
					totalApplications: data.totalApplications,
					totalInterviews: data.totalInterviews,
					totalTalents: data.totalTalents
				})
			}).catch(() => {})
		},
		onHide() {
			stopCountUp(this)
		},
		onUnload() {
			stopCountUp(this)
		},
		onPullDownRefresh() {
			const done = () => uni.stopPullDownRefresh()
			Promise.all([
				get('/biz/stats/admin/overview').then(data => {
					this.stats = data
				}).catch(() => {}),
				this.loadUnread()
			]).then(done, done)
		},
		methods: {
			appStatus: appStatusText,
			aiPartText,
			aiProbeText,
			// 顶部的大模型状态胶囊：只看配置，不调用大模型
			loadAiStatus() {
				return loadAiStatus().then(status => {
					this.aiStatusRaw = status
					this.aiStatus = aiStatusView(status)
				})
			},
			// 点胶囊展开 / 收起详情；展开时重新取一次状态
			toggleAiPanel() {
				this.showAiPanel = !this.showAiPanel
				if (this.showAiPanel) this.loadAiStatus()
			},
			// 测试连接：真的各发一句话给对话模型和向量化模型
			testAi() {
				if (this.aiTesting) return
				this.aiTesting = true
				post('/biz/ai/test', {}, { timeout: AI_TIMEOUT }).then(data => {
					this.aiTesting = false
					this.aiTest = data
				}).catch(e => {
					this.aiTesting = false
					uni.showToast({ title: e.message || '测试失败', icon: 'none' })
				})
			},
			// 未读数拿不到就不显示，不影响这一页的其它内容
			loadUnread() {
				return get('/biz/notifications/unread-count').then(r => {
					this.unread = r.count || 0
				}).catch(() => {})
			},
			barHeight(v) {
				if (!v) return 6
				return Math.max(10, Math.round(v * 120 / this.maxTrend))
			},
			pct(v, max) {
				return Math.round((v || 0) * 100 / max)
			},
			statusColor(s) {
				switch (s) {
					case 'SUBMITTED': return '#6366f1'
					case 'VIEWED': return '#06b6d4'
					case 'INTERVIEWING': return '#f59e0b'
					case 'OFFER': return '#10b981'
					case 'REJECTED': return '#ef4444'
					default: return '#94a3b8'
				}
			},
			go(url) {
				uni.navigateTo({ url })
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
	/* 大模型接入详情：一行一个模型，左边是名称、右边是连的哪一家 */
	.ai-row {
		display: flex;
		align-items: flex-start;
		gap: 10px;
		padding: 7px 0;
		border-bottom: 1px dashed var(--line);
		font-size: 13px;
	}

	.ai-k {
		width: 76px;
		flex-shrink: 0;
		color: var(--muted);
	}

	.ai-v {
		flex: 1;
		min-width: 0;
		color: var(--ink);
		word-break: break-all;
	}

	.ai-actions {
		gap: 10px;
		margin-top: 12px;
	}

	.ai-test {
		margin-top: 10px;
		padding-top: 4px;
	}

	.ai-ok {
		color: #059669;
	}

	.ai-bad {
		color: #dc2626;
	}

	/* 这三张卡片新加了明细页，在标题旁写明可以点进去 */
	.stat-more {
		margin-left: 6px;
		font-size: 11px;
		font-weight: 600;
		color: var(--brand);
	}

	/* 管理员只有四个入口，宽屏下保持一行四个，不要拉得太开 */
	@media (min-width: 760px) {
		.admin-menu {
			grid-template-columns: repeat(4, 1fr);
		}
	}

	.dash-row {
		display: flex;
		flex-direction: column;
	}

	@media (min-width: 900px) {
		.dash-row {
			flex-direction: row;
			gap: 14px;
		}

		.dash-col {
			flex: 1;
			min-width: 0;
		}
	}

	.trend {
		display: flex;
		align-items: flex-end;
		height: 190px;
		padding-top: 10px;
	}

	.trend-col {
		flex: 1;
		text-align: center;
		display: flex;
		flex-direction: column;
		align-items: center;
		justify-content: flex-end;
	}

	.trend-cnt {
		font-size: 11px;
		color: var(--ink-3);
		margin-bottom: 4px;
	}

	.trend-bar-wrap {
		height: 118px;
		display: flex;
		align-items: flex-end;
	}

	/* 纵向的条从下往上长；最多的一天用品牌色 */
	.trend-bar {
		width: 18px;
		background: var(--brand-soft-2);
		border-radius: 6px 6px 0 0;
		transform-origin: bottom;
		animation: growY 0.5s var(--ease) backwards;
	}

	.trend-bar.hot {
		background: var(--brand-gradient);
		box-shadow: 0 4px 10px -4px rgba(79, 70, 229, 0.4);
	}

	.trend-label {
		font-size: 11px;
		color: var(--muted);
		margin-top: 6px;
	}

	.dist-row {
		display: flex;
		align-items: center;
		margin-bottom: 12px;
	}

	.dist-name {
		width: 68px;
		flex-shrink: 0;
		font-size: 12.5px;
		color: var(--ink-3);
		display: flex;
		align-items: center;
	}

	.dist-dot {
		width: 8px;
		height: 8px;
		border-radius: 50%;
		margin-right: 6px;
		flex-shrink: 0;
	}

	.dist-val {
		width: 30px;
		text-align: right;
		font-size: 13px;
		color: var(--ink);
	}

	.dash-col .bar-fill {
		transform-origin: left;
		animation: growX 0.6s var(--ease) backwards;
	}
</style>
