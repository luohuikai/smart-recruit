<template>
	<view class="page">
		<view class="empty card" v-if="!list.length && !loading">
			<view class="empty-ico">🗓️</view>
			<view class="empty-title">暂无面试安排</view>
			<view class="empty-desc">HR 预约面试后会在这里通知你，记得留意消息</view>
			<button class="btn btn-small btn-plain" @click="goApplications">去看我的投递</button>
		</view>

		<view class="stagger">
			<view class="card iv-card" v-for="item in list" :key="item.id">
				<view class="iv-main">
					<!-- 左边：日期块 -->
					<view class="date-tile" :class="{ past: item.status !== 'SCHEDULED' }">
						<view class="date-day num">{{ dayOf(item.interviewTime) }}</view>
						<view class="date-month">{{ monthOf(item.interviewTime) }}</view>
					</view>
					<view class="flex1">
						<view class="row between iv-head">
							<text class="iv-title">{{ item.jobTitle }}</text>
							<text class="tag tag-dot" :class="statusClass(item.status)">{{ ivStatus(item.status) }}</text>
						</view>
						<view class="iv-line"><text class="iv-ico">🕒</text><text class="flex1">面试时间 {{ fmt(item.interviewTime) }}</text><text class="tag tag-orange soon" v-if="isSoon(item.interviewTime)">{{ whenText(item.interviewTime) }}</text></view>
						<view class="iv-line"><text class="iv-ico">🏢</text><text class="flex1">{{ item.companyName }} · 面试官 {{ item.hrName }}</text></view>
						<view class="iv-line"><text class="iv-ico">{{ item.type === 'OFFLINE' ? '📍' : '💻' }}</text><text class="flex1">面试方式 {{ item.type === 'OFFLINE' ? '线下面试' : '线上面试' }}</text></view>
						<view class="iv-loc" v-if="item.location" @click="copyText(item.location)">
							<text class="flex1">{{ item.location }}</text>
							<text class="copy-act">复制</text>
						</view>
						<view class="iv-remark" v-if="item.remark">备注：{{ item.remark }}</view>
					</view>
				</view>
				<view class="iv-foot" v-if="item.status === 'SCHEDULED'">
					<text class="tiny">不能按时参加？请提前取消并告知 HR</text>
					<button class="btn btn-small btn-ghost" @click="cancel(item.id)">取消面试</button>
				</view>
			</view>
		</view>
		<!-- 智能助手：右下角悬浮入口 -->
		<assistant />
	</view>
</template>

<script>
	import { get, put } from '../../utils/request.js'
	import { requireLogin } from '../../utils/auth.js'
	import { fmtTime, ivStatusText, statusClass, whenText } from '../../utils/format.js'
	import { copyText } from '../../utils/ui.js'

	export default {
		data() {
			return {
				list: [],
				loading: false
			}
		},
		onShow() {
			if (!requireLogin('SEEKER')) return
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
			copyText,
			dayOf(t) {
				return t ? String(t).substring(8, 10) : '--'
			},
			monthOf(t) {
				return t ? String(t).substring(5, 7) + '月' : ''
			},
			// 今天或明天的面试，在时间后面标一下
			isSoon(t) {
				const text = whenText(t)
				return text.indexOf('今天') === 0 || text.indexOf('明天') === 0
			},
			whenText,
			goApplications() {
				uni.navigateTo({ url: '/pages/seeker/applications' })
			},
			load() {
				this.loading = true
				return get('/biz/interviews/my').then(list => {
					this.loading = false
					this.list = list || []
				}).catch(() => {
					this.loading = false
				})
			},
			cancel(id) {
				uni.showModal({
					title: '提示',
					content: '确定取消该面试吗？',
					success: (r) => {
						if (r.confirm) {
							put(`/biz/interviews/${id}/status`, { status: 'CANCELLED' }).then(() => {
								uni.showToast({ title: '已取消', icon: 'none' })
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
	.iv-main {
		display: flex;
		align-items: flex-start;
		gap: 14px;
	}

	/* 日期块（.date-tile / .date-day / .date-month）是 App.vue 里的公共样式，首页的日程提示也用它 */

	.iv-head {
		align-items: flex-start;
		gap: 8px;
	}

	.iv-title {
		flex: 1;
		min-width: 0;
		font-size: 15.5px;
		font-weight: 700;
		color: var(--ink);
		line-height: 1.4;
	}

	.iv-head .tag {
		margin: 0;
		flex-shrink: 0;
	}

	.iv-line {
		display: flex;
		align-items: center;
		gap: 6px;
		font-size: 12.5px;
		color: var(--ink-3);
		margin-top: 6px;
		line-height: 1.6;
	}

	.iv-ico {
		flex-shrink: 0;
		width: 16px;
		text-align: center;
	}

	.soon {
		margin: 0;
	}

	.iv-loc {
		display: flex;
		align-items: center;
		font-size: 12.5px;
		color: var(--ink-2);
		margin-top: 8px;
		background: var(--fill);
		border-radius: 10px;
		padding: 7px 10px;
		line-height: 1.6;
		word-break: break-all;
	}

	.iv-remark {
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
</style>
