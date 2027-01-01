<template>
	<view class="page">
		<view class="sticky-bar">
			<view class="tabs">
				<view class="tab" v-for="f in filters" :key="f.value" :class="{ active: status === f.value }" @click="changeStatus(f.value)">{{ f.label }}</view>
			</view>
		</view>

		<view class="search-box">
			<text class="search-ico">🔍</text>
			<input class="search-input" v-model="keyword" placeholder="搜索岗位 / 企业" confirm-type="search" @confirm="load(true)" />
			<button class="btn btn-small search-btn" @click="load(true)">搜索</button>
		</view>

		<view class="stagger" v-if="list.length">
			<view class="card job-card" v-for="job in list" :key="job.id">
				<view class="row between job-head">
					<view class="job-title">{{ job.title }}</view>
					<text class="tag tag-dot" :class="statusClass(job.status)">{{ jobStatus(job.status) }}</text>
				</view>
				<view class="salary">{{ salary(job.salaryMin, job.salaryMax) }}<text class="salary-unit"> / 月</text></view>
				<view class="job-company">
					<view class="avatar avatar-sm" :class="avatarTint(job.companyName)">{{ avatarText(job.companyName) }}</view>
					<text class="company-name">{{ job.companyName }}</text>
					<text class="muted">HR {{ job.hrName }}</text>
				</view>
				<view class="job-meta">
					<text class="meta-item">📍 {{ job.city || '不限' }}</text>
					<text class="meta-item">👀 {{ job.viewCount || 0 }} 次浏览</text>
					<text class="meta-item">🕐 {{ fmt(job.createdAt) }} 发布</text>
				</view>
				<view class="row job-acts">
					<button v-if="job.status !== 'CLOSED'" class="btn btn-small btn-ghost" @click="setStatus(job, 'CLOSED')">关闭岗位</button>
					<button v-else class="btn btn-small btn-plain" @click="setStatus(job, 'PUBLISHED')">重新发布</button>
				</view>
			</view>
		</view>

		<view class="empty card" v-if="!list.length && !loading">
			<view class="empty-ico">💼</view>
			<view class="empty-title">{{ keyword ? '没有找到匹配的岗位' : '暂无岗位' }}</view>
			<view class="empty-desc">{{ keyword ? '换个关键词，或清除搜索' : '换个状态看看' }}</view>
			<button class="btn btn-small btn-plain" v-if="keyword" @click="clearSearch">清除搜索</button>
			<button class="btn btn-small btn-plain" v-else-if="status" @click="changeStatus('')">看全部</button>
		</view>
		<view class="list-end" v-if="loading && !list.length">正在加载岗位…</view>

		<view class="load-more" v-if="hasMore" @click="load(false)">加载更多 ↓</view>
		<view class="list-end" v-else-if="list.length">— 已经到底了 —</view>
		<!-- 智能助手：右下角悬浮入口 -->
		<assistant />
	</view>
</template>

<script>
	import { get, put } from '../../utils/request.js'
	import { requireLogin } from '../../utils/auth.js'
	import { salaryText, fmtDate, jobStatusText, statusClass } from '../../utils/format.js'
	import { avatarText, avatarTint } from '../../utils/ui.js'
	import { loadPage, refreshPages } from '../../utils/paging.js'

	export default {
		data() {
			return {
				status: '',
				filters: [
					{ value: '', label: '全部' },
					{ value: 'PUBLISHED', label: '招聘中' },
					{ value: 'CLOSED', label: '已关闭' },
					{ value: 'DRAFT', label: '草稿' }
				],
				keyword: '',
				list: [],
				page: 1,
				size: 8,
				hasMore: false,
				total: 0,
				loading: false
			}
		},
		onShow() {
			if (!requireLogin('ADMIN')) return
			// 第一次进来显示骨架屏；从别的页面返回时列表还在，就静默刷新，不闪骨架屏、滚动位置也不丢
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
			salary: salaryText,
			fmt: fmtDate,
			jobStatus: jobStatusText,
			statusClass,
			avatarText,
			avatarTint,
			changeStatus(s) {
				this.status = s
				this.load(true)
			},
			clearSearch() {
				this.keyword = ''
				this.load(true)
			},
			// 取某一页，带上当前的筛选条件；加载、回到页面时的刷新都走它
			fetchPage(page) {
				return get('/biz/admin/jobs', {
					status: this.status,
					keyword: this.keyword,
					page,
					size: this.size
				})
			},
			load(reset) {
				return loadPage(this, reset, this.fetchPage)
			},
			setStatus(job, target) {
				put(`/biz/admin/jobs/${job.id}/status`, { status: target }).then(() => {
					uni.showToast({ title: target === 'CLOSED' ? '已关闭岗位' : '已重新发布', icon: 'none' })
					this.load(true)
				}).catch(() => {})
			}
		}
	}
</script>

<style>
	.job-head {
		align-items: flex-start;
		gap: 8px;
	}

	.job-head .job-title {
		flex: 1;
		min-width: 0;
	}

	.job-head .tag {
		margin: 0;
		flex-shrink: 0;
	}

	.salary {
		margin-top: 6px;
	}

	.salary-unit {
		font-size: 12px;
		font-weight: 500;
		color: #fb923c;
	}

	.job-company {
		display: flex;
		align-items: center;
		gap: 8px;
		margin-top: 10px;
	}

	.company-name {
		font-size: 13px;
		color: var(--ink-2);
		font-weight: 600;
	}

	.job-company .muted {
		margin-left: auto;
	}

	.job-meta {
		display: flex;
		flex-wrap: wrap;
		gap: 6px 8px;
		margin-top: 10px;
	}

	.meta-item {
		font-size: 12px;
		color: var(--ink-3);
		background: var(--fill);
		border: 1px solid #eef2f7;
		border-radius: 6px;
		padding: 2px 8px;
	}

	.job-acts {
		gap: 8px;
		margin-top: 12px;
		padding-top: 12px;
		border-top: 1px solid #f1f4f9;
	}

	.job-acts .btn {
		margin: 0;
	}
</style>
