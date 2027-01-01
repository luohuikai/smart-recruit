<template>
	<view class="page">
		<view class="sticky-bar">
			<view class="tabs">
				<view class="tab" v-for="f in filters" :key="f.value" :class="{ active: status === f.value }" @click="changeStatus(f.value)">{{ f.label }}</view>
			</view>
		</view>

		<view class="search-box">
			<text class="search-ico">🔍</text>
			<input class="search-input" v-model="keyword" placeholder="搜索岗位 / 企业 / 候选人" confirm-type="search" @confirm="load(true)" />
			<button class="btn btn-small search-btn" @click="load(true)">搜索</button>
		</view>

		<view class="stagger" v-if="list.length">
			<!-- 一条投递：哪个岗位、谁投的、现在走到哪一步 -->
			<view class="card" v-for="a in list" :key="a.id">
				<view class="rec-head">
					<view class="flex1">
						<view class="rec-title">{{ a.jobTitle || '岗位已删除' }}</view>
						<view class="rec-sub">投递于 {{ fmt(a.createdAt) }}</view>
					</view>
					<text class="tag tag-dot" :class="statusClass(a.status)">{{ appStatusText(a.status) }}</text>
				</view>
				<view class="rec-lines">
					<view class="rec-line"><text class="rec-ico">👤</text><text class="flex1">候选人：{{ candidate(a) }}</text></view>
					<view class="rec-line"><text class="rec-ico">🏢</text><text class="flex1">{{ a.companyName || '—' }}<text v-if="a.jobCity"> · {{ a.jobCity }}</text></text></view>
					<view class="rec-line"><text class="rec-ico">🎯</text><text class="flex1">匹配分：{{ a.matchScore == null ? '还没有算出来' : a.matchScore + ' 分' }}</text></view>
				</view>
			</view>
		</view>

		<view class="empty card" v-if="!list.length && !loading">
			<view class="empty-ico">📮</view>
			<view class="empty-title">{{ keyword || status ? '没有找到匹配的投递' : '还没有投递' }}</view>
			<view class="empty-desc">{{ keyword || status ? '换个关键词，或清除筛选看看全部' : '求职者投出简历后，记录会出现在这里' }}</view>
			<button class="btn btn-small btn-plain" v-if="keyword || status" @click="clearFilter">看全部</button>
		</view>
		<view class="list-end" v-if="loading && !list.length">正在加载投递记录…</view>

		<view class="load-more" v-if="hasMore" @click="load(false)">加载更多 ↓</view>
		<view class="list-end" v-else-if="list.length">— 已经到底了 —</view>
		<!-- 智能助手：右下角悬浮入口 -->
		<assistant />
	</view>
</template>

<script>
	import { get } from '../../utils/request.js'
	import { requireLogin } from '../../utils/auth.js'
	import { fmtTime, appStatusText, statusClass } from '../../utils/format.js'
	import { loadPage, refreshPages } from '../../utils/paging.js'

	export default {
		data() {
			return {
				status: '',
				filters: [
					{ value: '', label: '全部' },
					{ value: 'SUBMITTED', label: '已投递' },
					{ value: 'VIEWED', label: '已查看' },
					{ value: 'INTERVIEWING', label: '面试中' },
					{ value: 'OFFER', label: '已录用' },
					{ value: 'REJECTED', label: '不合适' },
					{ value: 'WITHDRAWN', label: '已撤回' }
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
			appStatusText,
			statusClass,
			// 档案里有真实姓名时两个都写，方便对照
			candidate(a) {
				if (a.realName && a.realName !== a.seekerName) return a.realName + '（' + (a.seekerName || '—') + '）'
				return a.realName || a.seekerName || '—'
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
				return get('/biz/admin/applications', {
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
