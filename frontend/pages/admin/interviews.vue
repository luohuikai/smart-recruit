<template>
	<view class="page">
		<view class="sticky-bar">
			<view class="tabs">
				<view class="tab" v-for="f in filters" :key="f.value" :class="{ active: status === f.value }" @click="changeStatus(f.value)">{{ f.label }}</view>
			</view>
		</view>

		<view class="search-box">
			<text class="search-ico">🔍</text>
			<input class="search-input" v-model="keyword" placeholder="搜索岗位 / 企业 / 候选人 / HR" confirm-type="search" @confirm="load(true)" />
			<button class="btn btn-small search-btn" @click="load(true)">搜索</button>
		</view>

		<view class="stagger" v-if="list.length">
			<!-- 一场面试：哪个岗位、谁和谁、什么时候、线上还是线下 -->
			<view class="card" v-for="i in list" :key="i.id">
				<view class="rec-head">
					<view class="flex1">
						<view class="rec-title">{{ i.jobTitle || '岗位已删除' }}</view>
						<view class="rec-sub">{{ whenText(i.interviewTime) }} · {{ fmt(i.interviewTime) }}</view>
					</view>
					<text class="tag tag-dot" :class="statusClass(i.status)">{{ ivStatusText(i.status) }}</text>
				</view>
				<view class="rec-lines">
					<view class="rec-line"><text class="rec-ico">👤</text><text class="flex1">候选人：{{ candidate(i) }}</text></view>
					<view class="rec-line"><text class="rec-ico">🏢</text><text class="flex1">{{ i.companyName || '—' }}<text v-if="i.hrName"> · HR {{ i.hrName }}</text></text></view>
					<view class="rec-line"><text class="rec-ico">{{ i.type === 'OFFLINE' ? '📍' : '💻' }}</text><text class="flex1">{{ i.type === 'OFFLINE' ? '线下面试' : '线上面试' }}<text v-if="i.location"> · {{ i.location }}</text></text></view>
				</view>
			</view>
		</view>

		<view class="empty card" v-if="!list.length && !loading">
			<view class="empty-ico">🗓️</view>
			<view class="empty-title">{{ keyword || status ? '没有找到匹配的面试' : '还没有面试' }}</view>
			<view class="empty-desc">{{ keyword || status ? '换个关键词，或清除筛选看看全部' : 'HR 为候选人预约面试后，记录会出现在这里' }}</view>
			<button class="btn btn-small btn-plain" v-if="keyword || status" @click="clearFilter">看全部</button>
		</view>
		<view class="list-end" v-if="loading && !list.length">正在加载面试记录…</view>

		<view class="load-more" v-if="hasMore" @click="load(false)">加载更多 ↓</view>
		<view class="list-end" v-else-if="list.length">— 已经到底了 —</view>
		<!-- 智能助手：右下角悬浮入口 -->
		<assistant />
	</view>
</template>

<script>
	import { get } from '../../utils/request.js'
	import { requireLogin } from '../../utils/auth.js'
	import { fmtTime, whenText, ivStatusText, statusClass } from '../../utils/format.js'
	import { loadPage, refreshPages } from '../../utils/paging.js'

	export default {
		data() {
			return {
				status: '',
				filters: [
					{ value: '', label: '全部' },
					{ value: 'SCHEDULED', label: '已预约' },
					{ value: 'COMPLETED', label: '已完成' },
					{ value: 'CANCELLED', label: '已取消' }
				],
				keyword: '',
				list: [],
				page: 1,
				size: 10,
				hasMore: false,
				total: 0,
				loading: false
			}
		},
		onShow() {
			if (!requireLogin('ADMIN')) return
			// 第一次进来直接加载；从别的页面返回时列表还在，就静默刷新，滚动位置也不丢
			if (this.list.length) refreshPages(this, this.fetchPage)
			else this.load(true)
		},
		onPullDownRefresh() {
			const done = () => uni.stopPullDownRefresh()
			this.load(true).then(done, done)
		},
		onReachBottom() {
			if (this.hasMore) this.load(false)
		},
		methods: {
			fmt: fmtTime,
			whenText,
			ivStatusText,
			statusClass,
			// 档案里有真实姓名时两个都写，方便对照
			candidate(i) {
				if (i.realName && i.realName !== i.seekerName) return i.realName + '（' + (i.seekerName || '—') + '）'
				return i.realName || i.seekerName || '—'
			},
			changeStatus(s) {
				this.status = s
				this.load(true)
			},
			clearFilter() {
				this.keyword = ''
				this.status = ''
				this.load(true)
			},
			// 取某一页，带上当前的筛选条件；加载、回到页面时的刷新都走它
			fetchPage(page) {
				return get('/biz/admin/interviews', {
					keyword: this.keyword,
					status: this.status,
					page,
					size: this.size
				})
			},
			load(reset) {
				return loadPage(this, reset, this.fetchPage)
			}
		}
	}
</script>
