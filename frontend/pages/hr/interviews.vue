<template>
	<view class="page">
		<view class="empty card" v-if="!list.length && !loading">
			<view class="empty-ico">🗓️</view>
			<view class="empty-title">暂无面试安排</view>
			<view class="empty-desc">在候选人详情里可以预约面试，候选人会收到通知</view>
			<button class="btn btn-small btn-plain" @click="goApplications">去投递管理</button>
		</view>

		<view class="stagger">
			<view class="card iv-card card-click" v-for="item in list" :key="item.id" @click="goDetail(item.id)">
				<view class="iv-main">
					<view class="date-tile" :class="{ past: item.status !== 'SCHEDULED' }">
						<view class="date-day num">{{ dayOf(item.interviewTime) }}</view>
						<view class="date-month">{{ monthOf(item.interviewTime) }}</view>
					</view>
					<view class="flex1">
						<view class="row between iv-head">
							<view class="iv-name">
								<view class="avatar avatar-sm" :class="avatarTint(item.realName || item.seekerName)">{{ avatarText(item.realName || item.seekerName) }}</view>
								<text class="iv-title">{{ item.realName || item.seekerName }}</text>
							</view>
							<text class="tag tag-dot" :class="statusClass(item.status)">{{ ivStatus(item.status) }}</text>
						</view>
						<view class="iv-line">💼 应聘 {{ item.jobTitle }}</view>
						<view class="iv-line">🕒 {{ fmt(item.interviewTime) }}</view>
						<view class="iv-line">{{ item.type === 'OFFLINE' ? '🏢 线下面试' : '💻 线上面试' }}<text v-if="item.location"> · {{ item.location }}</text></view>
						<view class="iv-line" v-if="item.remark">备注：{{ item.remark }}</view>
					</view>
				</view>
				<view class="iv-foot">
					<text class="tiny">出题 · 文字面试记录 · 面试评价</text>
					<text class="cand-go">进入面试详情 ›</text>
				</view>
			</view>
		</view>
		<!-- 智能助手：右下角悬浮入口 -->
		<assistant />
	</view>
</template>

<script>
	import { get } from '../../utils/request.js'
	import { requireLogin } from '../../utils/auth.js'
	import { fmtTime, ivStatusText, statusClass } from '../../utils/format.js'
	import { avatarText, avatarTint } from '../../utils/ui.js'

	export default {
		data() {
			return {
				list: [],
				loading: false
			}
		},
		onShow() {
			if (!requireLogin('HR')) return
			this.load()
		},
		onPullDownRefresh() {
			const done = () => uni.stopPullDownRefresh()
			this.load().then(done, done)
		},
		methods: {
			fmt: fmtTime,
			ivStatus: ivStatusText,
			statusClass,
			avatarText,
			avatarTint,
			dayOf(t) {
				return t ? String(t).substring(8, 10) : '--'
			},
			monthOf(t) {
				return t ? String(t).substring(5, 7) + '月' : ''
			},
			goApplications() {
				uni.navigateTo({ url: '/pages/hr/applications' })
			},
			load() {
				this.loading = true
				return get('/biz/interviews/hr').then(list => {
					this.loading = false
					this.list = list || []
				}).catch(() => {
					this.loading = false
				})
			},
			goDetail(id) {
				uni.navigateTo({
					url: '/pages/hr/interview-detail?id=' + id
				})
			}
		}
	}
</script>

<style>
	.iv-main {
		display: flex;
		align-items: flex-start;
		gap: 14px;
	}

	/* 日期块（.date-tile / .date-day / .date-month）是 App.vue 里的公共样式 */

	.iv-head {
		align-items: center;
		gap: 8px;
	}

	.iv-name {
		flex: 1;
		min-width: 0;
		display: flex;
		align-items: center;
		gap: 8px;
	}

	.iv-title {
		font-size: 15.5px;
		font-weight: 700;
		color: var(--ink);
	}

	.iv-head .tag {
		margin: 0;
		flex-shrink: 0;
	}

	.iv-line {
		font-size: 12.5px;
		color: var(--ink-3);
		margin-top: 6px;
		line-height: 1.6;
	}

	.iv-foot {
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: 10px;
		margin-top: 12px;
		padding-top: 12px;
		border-top: 1px solid #f1f4f9;
	}

	.cand-go {
		font-size: 12.5px;
		font-weight: 600;
		color: var(--brand);
	}
</style>
