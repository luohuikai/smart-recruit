<template>
	<view class="page" v-if="stats">
		<!-- 四个总数：数字从 0 滚上来 -->
		<view class="stat-grid stat-grid-4">
			<view class="stat-card">
				<view class="stat-top"><view class="stat-icon si-blue">💼</view></view>
				<view class="stat-num num">{{ shown.totalJobs || 0 }}</view>
				<view class="stat-label">岗位总数</view>
				<view class="stat-foot">在招 {{ stats.publishedJobs || 0 }} · 关闭 {{ stats.closedJobs || 0 }}</view>
			</view>
			<view class="stat-card">
				<view class="stat-top"><view class="stat-icon si-green">📮</view></view>
				<view class="stat-num num">{{ shown.totalApplications || 0 }}</view>
				<view class="stat-label">收到投递总数</view>
				<view class="stat-foot">近 7 日 {{ trendTotal }} 份</view>
			</view>
			<view class="stat-card">
				<view class="stat-top"><view class="stat-icon si-amber">🗓️</view></view>
				<view class="stat-num num">{{ shown.totalInterviews || 0 }}</view>
				<view class="stat-label">面试总数</view>
				<view class="stat-foot">已完成 {{ stats.completedInterviews || 0 }} · 待面试 {{ stats.scheduledInterviews || 0 }}</view>
			</view>
			<view class="stat-card">
				<view class="stat-top"><view class="stat-icon si-rose">🎉</view></view>
				<view class="stat-num num">{{ shown.offerCount || 0 }}</view>
				<view class="stat-label">已录用人数</view>
				<view class="stat-foot">录用率 {{ offerRate }}%</view>
			</view>
		</view>

		<!-- 两个比率：由上面的数字算出来 -->
		<view class="rate-grid">
			<view class="card rate-card">
				<view class="ring ring-sm" :style="'background: conic-gradient(#10b981 ' + offerRate + '%, #eef1f6 0)'">
					<view class="ring-inner"><view class="ring-num num">{{ shown.offerRate || 0 }}<text class="ring-unit">%</text></view></view>
				</view>
				<view class="flex1">
					<view class="rate-title">录用率</view>
					<view class="rate-desc">已录用 ÷ 收到投递</view>
				</view>
			</view>
			<view class="card rate-card">
				<view class="ring ring-sm" :style="'background: conic-gradient(#4f46e5 ' + doneRate + '%, #eef1f6 0)'">
					<view class="ring-inner"><view class="ring-num num">{{ shown.doneRate || 0 }}<text class="ring-unit">%</text></view></view>
				</view>
				<view class="flex1">
					<view class="rate-title">面试完成率</view>
					<view class="rate-desc">已完成 ÷ 面试总数</view>
				</view>
			</view>
		</view>

		<view class="dash-row">
			<view class="card dash-col">
				<view class="section-title"><text class="sec-bar"></text>投递状态分布</view>
				<view class="dist-row" v-for="(d, i) in stats.applicationStatusDist" :key="d.status">
					<view class="dist-name">
						<text class="dist-dot" :style="{ background: statusColor(d.status) }"></text>{{ appStatus(d.status) }}
					</view>
					<view class="bar-track">
						<view class="bar-fill grow" :style="{ width: pct(d.cnt, maxDist) + '%', background: statusColor(d.status), animationDelay: (i * 70) + 'ms' }"></view>
					</view>
					<view class="dist-val num">{{ d.cnt }}</view>
				</view>
				<view class="empty" v-if="!stats.applicationStatusDist || !stats.applicationStatusDist.length">暂无投递数据</view>
			</view>

			<view class="card dash-col">
				<view class="card-head">
					<view class="section-title"><text class="sec-bar"></text>近 7 日投递趋势</view>
					<text class="tiny">最多的一天 {{ maxTrend }} 份</text>
				</view>
				<view class="trend">
					<view class="trend-col" v-for="(t, i) in stats.applicationTrend" :key="t.label">
						<view class="trend-cnt num">{{ t.cnt }}</view>
						<view class="trend-bar-wrap">
							<view class="trend-bar grow" :class="{ hot: t.cnt === maxTrend && t.cnt > 0 }"
								:style="{ height: barHeight(t.cnt) + 'px', animationDelay: (i * 60) + 'ms' }"></view>
						</view>
						<view class="trend-label">{{ t.label }}</view>
					</view>
				</view>
				<view class="empty" v-if="!stats.applicationTrend || !stats.applicationTrend.length">暂无数据</view>
			</view>
		</view>

		<view class="card">
			<view class="section-title"><text class="sec-bar"></text>热门岗位 TOP5（按投递量）</view>
			<view class="top-row" v-for="(t, i) in stats.topJobs" :key="i">
				<text class="top-index" :class="'top-' + (i + 1)">{{ i + 1 }}</text>
				<view class="flex1 top-main">
					<view class="top-title">{{ t.title }}</view>
					<view class="bar-track top-bar">
						<view class="bar-fill grow" :style="{ width: pct(t.cnt, topMax) + '%', animationDelay: (i * 70) + 'ms' }"></view>
					</view>
				</view>
				<text class="top-cnt num">{{ t.cnt }} 份投递</text>
			</view>
			<view class="empty" v-if="!stats.topJobs || !stats.topJobs.length">暂无数据</view>
		</view>
		<!-- 智能助手：右下角悬浮入口 -->
		<assistant />
	</view>
</template>

<script>
	import { get } from '../../utils/request.js'
	import { requireLogin } from '../../utils/auth.js'
	import { appStatusText } from '../../utils/format.js'
	import { countUp, stopCountUp } from '../../utils/ui.js'

	export default {
		data() {
			return {
				stats: null,
				// 卡片上正在滚动显示的数字
				shown: {}
			}
		},
		computed: {
			maxDist() {
				const list = this.stats && this.stats.applicationStatusDist ? this.stats.applicationStatusDist : []
				return Math.max(1, ...list.map(d => d.cnt || 0))
			},
			maxTrend() {
				const list = this.stats && this.stats.applicationTrend ? this.stats.applicationTrend : []
				return Math.max(0, ...list.map(t => t.cnt || 0))
			},
			trendTotal() {
				const list = this.stats && this.stats.applicationTrend ? this.stats.applicationTrend : []
				return list.reduce((sum, t) => sum + (t.cnt || 0), 0)
			},
			topMax() {
				const list = this.stats && this.stats.topJobs ? this.stats.topJobs : []
				return Math.max(1, ...list.map(t => t.cnt || 0))
			},
			// 录用率：已录用占收到投递的比例
			offerRate() {
				if (!this.stats || !this.stats.totalApplications) return 0
				return Math.round((this.stats.offerCount || 0) * 100 / this.stats.totalApplications)
			},
			doneRate() {
				if (!this.stats || !this.stats.totalInterviews) return 0
				return Math.round((this.stats.completedInterviews || 0) * 100 / this.stats.totalInterviews)
			}
		},
		onShow() {
			if (!requireLogin('HR')) return
			this.load()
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
			appStatus: appStatusText,
			pct(v, max) {
				return Math.round((v || 0) * 100 / max)
			},
			barHeight(v) {
				if (!v) return 4
				return Math.max(8, Math.round(v * 110 / this.maxTrend))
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
			load() {
				return get('/biz/stats/hr/overview').then(data => {
					this.stats = data
					const rate = (part, total) => total ? Math.round((part || 0) * 100 / total) : 0
					countUp(this, 'shown', {
						totalJobs: data.totalJobs,
						totalApplications: data.totalApplications,
						totalInterviews: data.totalInterviews,
						offerCount: data.offerCount,
						offerRate: rate(data.offerCount, data.totalApplications),
						doneRate: rate(data.completedInterviews, data.totalInterviews)
					})
				}).catch(() => {})
			}
		}
	}
</script>

<style>
	.rate-grid {
		display: grid;
		grid-template-columns: repeat(2, 1fr);
		gap: 12px;
		margin-bottom: 14px;
	}

	.rate-card {
		display: flex;
		align-items: center;
		gap: 10px;
		padding: 14px;
		margin-bottom: 0;
	}

	.rate-card .ring {
		width: 52px;
		height: 52px;
	}

	.rate-card .ring-inner {
		width: 42px;
		height: 42px;
	}

	.rate-card .ring-num {
		font-size: 14px;
	}

	.rate-card .ring-unit {
		font-size: 9px;
	}

	.rate-title {
		font-size: 14px;
		font-weight: 700;
		color: var(--ink);
		white-space: nowrap;
	}

	.rate-desc {
		font-size: 11.5px;
		color: var(--muted);
		margin-top: 2px;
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

	.dist-row {
		display: flex;
		align-items: center;
		margin-bottom: 12px;
	}

	.dist-name {
		width: 72px;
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

	.bar-fill.grow,
	.trend-bar.grow {
		animation: growX 0.6s var(--ease) backwards;
	}

	.trend {
		display: flex;
		align-items: flex-end;
		height: 180px;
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
		height: 116px;
		display: flex;
		align-items: flex-end;
	}

	/* 纵向的条从下往上长 */
	.trend-bar {
		width: 18px;
		background: var(--brand-soft-2);
		border-radius: 6px 6px 0 0;
		transform-origin: bottom;
	}

	.trend-bar.grow {
		animation-name: growY;
	}

	/* 最多的一天用品牌色 */
	.trend-bar.hot {
		background: var(--brand-gradient);
		box-shadow: 0 4px 10px -4px rgba(79, 70, 229, 0.4);
	}

	.trend-label {
		font-size: 11px;
		color: var(--muted);
		margin-top: 6px;
	}

	.top-row {
		display: flex;
		align-items: center;
		padding: 10px 0;
		border-bottom: 1px solid #f4f6fa;
	}

	.top-row:last-child {
		border-bottom: none;
	}

	.top-index {
		width: 24px;
		height: 24px;
		line-height: 24px;
		text-align: center;
		background: #f1f5f9;
		color: #64748b;
		border-radius: 50%;
		font-size: 12px;
		font-weight: 700;
		margin-right: 10px;
		flex-shrink: 0;
	}

	.top-1 {
		background: linear-gradient(135deg, #fbbf24, #f59e0b);
		color: #fff;
		box-shadow: 0 4px 10px -4px rgba(245, 158, 11, 0.6);
	}

	.top-2 {
		background: linear-gradient(135deg, #cbd5e1, #94a3b8);
		color: #fff;
	}

	.top-3 {
		background: linear-gradient(135deg, #fdba74, #fb923c);
		color: #fff;
	}

	.top-title {
		font-size: 13.5px;
		font-weight: 600;
		color: var(--ink);
		overflow: hidden;
		white-space: nowrap;
		text-overflow: ellipsis;
	}

	.top-bar {
		height: 5px;
		margin: 6px 0 0;
	}

	.top-cnt {
		font-size: 12.5px;
		color: var(--ink-3);
		background: var(--fill);
		border: 1px solid #eef2f7;
		border-radius: 999px;
		padding: 2px 10px;
		white-space: nowrap;
		margin-left: 10px;
	}
</style>
