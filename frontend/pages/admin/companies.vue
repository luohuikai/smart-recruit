<template>
	<view class="page">
		<view class="search-box">
			<text class="search-ico">🔍</text>
			<input class="search-input" v-model="keyword" placeholder="搜索企业名称" confirm-type="search" @confirm="load(true)" />
			<button class="btn btn-small search-btn" @click="load(true)">搜索</button>
		</view>

		<view class="stagger" v-if="list.length">
			<view class="card company-card" v-for="c in list" :key="c.id">
				<view class="c-head">
					<view class="avatar avatar-lg" :class="avatarTint(c.name)">{{ avatarText(c.name) }}</view>
					<view class="flex1">
						<view class="c-name">{{ c.name }}</view>
						<view class="row wrap c-tags">
							<text class="tag tag-gray" v-if="c.industry">{{ c.industry }}</text>
							<text class="tag tag-gray" v-if="c.scale">{{ c.scale }}</text>
							<text class="tag tag-gray" v-if="c.city">{{ c.city }}</text>
						</view>
					</view>
					<text class="tag tag-purple c-count">{{ c.jobCount }} 个岗位</text>
				</view>
				<view class="c-lines">
					<view class="c-line"><text class="c-ico">👤</text>HR {{ c.hrName || '-' }}</view>
					<view class="c-line"><text class="c-ico">📍</text><text class="flex1">{{ c.address || '未填写地址' }}</text></view>
					<view class="c-line"><text class="c-ico">📅</text>{{ fmt(c.createdAt) }} 入驻</view>
				</view>
				<view class="c-desc" v-if="c.description">{{ c.description }}</view>
			</view>
		</view>

		<view class="empty card" v-if="!list.length && !loading">
			<view class="empty-ico">🏢</view>
			<view class="empty-title">{{ keyword ? '没有找到匹配的企业' : '暂无企业' }}</view>
			<view class="empty-desc">{{ keyword ? '换个关键词，或清除搜索' : '企业 HR 注册后会出现在这里' }}</view>
			<button class="btn btn-small btn-plain" v-if="keyword" @click="clearSearch">清除搜索</button>
		</view>
		<view class="list-end" v-if="loading && !list.length">正在加载企业…</view>

		<view class="load-more" v-if="hasMore" @click="load(false)">加载更多 ↓</view>
		<view class="list-end" v-else-if="list.length">— 共 {{ list.length }} 家企业 —</view>
		<!-- 智能助手：右下角悬浮入口 -->
		<assistant />
	</view>
</template>

<script>
	import { get } from '../../utils/request.js'
	import { requireLogin } from '../../utils/auth.js'
	import { fmtDate } from '../../utils/format.js'
	import { avatarText, avatarTint } from '../../utils/ui.js'
	import { loadPage, refreshPages } from '../../utils/paging.js'

	export default {
		data() {
			return {
				keyword: '',
				list: [],
				page: 1,
				size: 8,
				hasMore: false,
				loading: false,
				total: 0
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
			fmt: fmtDate,
			avatarText,
			avatarTint,
			clearSearch() {
				this.keyword = ''
				this.load(true)
			},
			// 取某一页，带上当前的筛选条件；加载、回到页面时的刷新都走它
			fetchPage(page) {
				return get('/biz/admin/companies', {
					keyword: this.keyword,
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

<style>
	.c-head {
		display: flex;
		align-items: flex-start;
		gap: 12px;
	}

	.c-name {
		font-size: 16.5px;
		font-weight: 700;
		color: var(--ink);
	}

	.c-tags {
		margin-top: 4px;
	}

	.c-tags .tag {
		margin-bottom: 0;
	}

	.c-count {
		margin: 2px 0 0 6px;
		flex-shrink: 0;
	}

	.c-lines {
		background: var(--fill);
		border-radius: 12px;
		padding: 4px 12px;
		margin-top: 12px;
	}

	.c-line {
		display: flex;
		align-items: center;
		font-size: 12.5px;
		color: var(--ink-2);
		padding: 6px 0;
		line-height: 1.6;
	}

	.c-line + .c-line {
		border-top: 1px solid #eef1f6;
	}

	.c-ico {
		width: 20px;
		flex-shrink: 0;
		text-align: center;
		margin-right: 4px;
	}

	/* 企业介绍最多显示三行 */
	.c-desc {
		font-size: 12.5px;
		color: var(--ink-3);
		line-height: 1.8;
		margin-top: 10px;
		display: -webkit-box;
		-webkit-box-orient: vertical;
		-webkit-line-clamp: 3;
		overflow: hidden;
	}
</style>
