<template>
	<view class="page">
		<view class="sticky-bar">
			<view class="tabs">
				<view class="tab" v-for="f in filters" :key="f.value" :class="{ active: role === f.value }" @click="changeRole(f.value)">{{ f.label }}</view>
			</view>
		</view>

		<view class="search-box">
			<text class="search-ico">🔍</text>
			<input class="search-input" v-model="keyword" placeholder="搜索用户名 / 昵称 / 手机号" confirm-type="search" @confirm="load(true)" />
			<button class="btn btn-small search-btn" @click="load(true)">搜索</button>
		</view>

		<view class="stagger" v-if="list.length">
			<view class="card user-card" v-for="u in list" :key="u.id">
				<view class="u-head">
					<view class="avatar" :class="avatarTint(u.nickname || u.username)">{{ avatarText(u.nickname || u.username) }}</view>
					<view class="flex1 u-info">
						<view class="u-name">{{ u.nickname || u.username }}</view>
						<view class="u-account">账号 {{ u.username }}</view>
					</view>
					<text class="tag" :class="roleClass(u.role)">{{ roleText(u.role) }}</text>
				</view>
				<view class="u-lines">
					<view class="u-line"><text class="u-ico">📱</text>{{ u.phone || '无手机号' }}</view>
					<view class="u-line"><text class="u-ico">✉️</text>{{ u.email || '无邮箱' }}</view>
					<view class="u-line"><text class="u-ico">📅</text>注册于 {{ fmt(u.createdAt) }}</view>
				</view>
				<view class="u-foot">
					<text class="tag tag-dot" :class="u.status === 1 ? 'tag-green' : 'tag-red'">{{ u.status === 1 ? '正常' : '已禁用' }}</text>
					<button v-if="u.role !== 'ADMIN'" class="btn btn-small" :class="u.status === 1 ? 'btn-ghost' : ''" @click="toggle(u)">{{ u.status === 1 ? '禁用账号' : '启用账号' }}</button>
					<text class="tiny" v-else>管理员账号不能在这里禁用</text>
				</view>
			</view>
		</view>

		<view class="empty card" v-if="!list.length && !loading">
			<view class="empty-ico">👥</view>
			<view class="empty-title">{{ keyword ? '没有找到匹配的用户' : '暂无用户' }}</view>
			<view class="empty-desc">{{ keyword ? '换个关键词，或清除搜索' : '换个身份分类看看' }}</view>
			<button class="btn btn-small btn-plain" v-if="keyword" @click="clearSearch">清除搜索</button>
			<button class="btn btn-small btn-plain" v-else-if="role" @click="changeRole('')">看全部</button>
		</view>
		<view class="list-end" v-if="loading && !list.length">正在加载用户…</view>

		<view class="load-more" v-if="hasMore" @click="load(false)">加载更多 ↓</view>
		<view class="list-end" v-else-if="list.length">— 已经到底了 —</view>
		<!-- 智能助手：右下角悬浮入口 -->
		<assistant />
	</view>
</template>

<script>
	import { get, put } from '../../utils/request.js'
	import { requireLogin } from '../../utils/auth.js'
	import { fmtDate, ROLE_TEXT } from '../../utils/format.js'
	import { avatarText, avatarTint } from '../../utils/ui.js'
	import { loadPage, refreshPages } from '../../utils/paging.js'

	export default {
		data() {
			return {
				role: '',
				filters: [
					{ value: '', label: '全部' },
					{ value: 'SEEKER', label: '求职者' },
					{ value: 'HR', label: '企业HR' },
					{ value: 'ADMIN', label: '管理员' }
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
			fmt: fmtDate,
			avatarText,
			avatarTint,
			roleText(r) {
				return ROLE_TEXT[r] || r
			},
			roleClass(r) {
				if (r === 'ADMIN') return 'tag-purple'
				if (r === 'HR') return 'tag-orange'
				return ''
			},
			changeRole(r) {
				this.role = r
				this.load(true)
			},
			clearSearch() {
				this.keyword = ''
				this.load(true)
			},
			// 取某一页，带上当前的筛选条件；加载、回到页面时的刷新都走它
			fetchPage(page) {
				return get('/user/admin/users', {
					role: this.role,
					keyword: this.keyword,
					page,
					size: this.size
				})
			},
			load(reset) {
				return loadPage(this, reset, this.fetchPage)
			},
			toggle(u) {
				const target = u.status === 1 ? 0 : 1
				const doIt = () => {
					put(`/user/admin/users/${u.id}/status`, { status: target }).then(() => {
						uni.showToast({ title: target === 1 ? '已启用' : '已禁用', icon: 'none' })
						this.load(true)
					}).catch(() => {})
				}
				if (target === 0) {
					uni.showModal({
						title: '确认禁用',
						content: `确定禁用账号「${u.username}」吗？禁用后该用户将被强制下线。`,
						success: r => {
							if (r.confirm) doIt()
						}
					})
				} else {
					doIt()
				}
			}
		}
	}
</script>

<style>
	.u-head {
		display: flex;
		align-items: center;
		gap: 12px;
	}

	.u-info {
		min-width: 0;
	}

	.u-name {
		font-size: 16px;
		font-weight: 700;
		color: var(--ink);
	}

	.u-account {
		font-size: 12.5px;
		color: var(--ink-3);
		margin-top: 2px;
	}

	.u-head .tag {
		margin: 0 0 0 6px;
		flex-shrink: 0;
	}

	.u-lines {
		background: var(--fill);
		border-radius: 12px;
		padding: 4px 12px;
		margin-top: 12px;
	}

	.u-line {
		display: flex;
		align-items: center;
		font-size: 12.5px;
		color: var(--ink-2);
		padding: 6px 0;
		line-height: 1.6;
	}

	.u-line + .u-line {
		border-top: 1px solid #eef1f6;
	}

	.u-ico {
		width: 20px;
		flex-shrink: 0;
		text-align: center;
		margin-right: 4px;
	}

	.u-foot {
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: 10px;
		margin-top: 12px;
		padding-top: 12px;
		border-top: 1px solid #f1f4f9;
	}

	.u-foot .tag {
		margin: 0;
	}

	.u-foot .btn {
		margin: 0;
	}
</style>
