<template>
	<view class="page page-narrow">
		<view class="row between msg-bar">
			<view class="chips">
				<text class="chip" :class="{ active: filter === 'ALL' }" @click="filter = 'ALL'">全部<text class="chip-n" v-if="list.length">{{ list.length }}</text></text>
				<text class="chip" :class="{ active: filter === 'UNREAD' }" @click="filter = 'UNREAD'">未读<text class="chip-n" v-if="unreadCount">{{ unreadCount }}</text></text>
			</view>
			<button class="btn btn-small btn-plain" :disabled="!unreadCount" @click="readAll">全部已读</button>
		</view>

		<view class="stagger" v-if="shown.length">
			<!-- 点一下弹出全文，并标记为已读 -->
			<view class="card msg card-click" :class="{ unread: item.isRead === 0 }" v-for="item in shown" :key="item.id" @click="read(item)">
				<view class="msg-ico" :class="typeTint(item.type)">{{ typeIcon(item.type) }}</view>
				<view class="flex1 msg-main">
					<view class="row between msg-head">
						<text class="msg-title">{{ item.title }}</text>
						<text class="tag msg-type" :class="typeClass(item.type)">{{ typeText(item.type) }}</text>
					</view>
					<view class="msg-content">{{ item.content }}</view>
					<view class="msg-time">{{ fmt(item.createdAt) }} · {{ agoText(item.createdAt) }}</view>
				</view>
				<view class="dot" v-if="item.isRead === 0"></view>
			</view>
		</view>

		<view class="empty card" v-if="!shown.length && !loading">
			<view class="empty-ico">{{ filter === 'UNREAD' ? '✅' : '🔔' }}</view>
			<view class="empty-title">{{ filter === 'UNREAD' ? '没有未读消息' : '暂无消息' }}</view>
			<view class="empty-desc">{{ filter === 'UNREAD' ? '全都看过了' : '投递、面试和评价有了进展，会在这里通知你' }}</view>
			<button class="btn btn-small btn-plain" v-if="filter === 'UNREAD'" @click="filter = 'ALL'">看全部</button>
		</view>
		<view class="list-end" v-if="loading && !list.length">正在加载消息…</view>

		<view class="load-more" v-if="hasMore" @click="load(false)">加载更多 ↓</view>
		<view class="list-end" v-else-if="shown.length">— 已经到底了 —</view>

		<!-- 点开一条消息：弹窗看全文（通知正文常常比卡片上那两行长），同时标记为已读 -->
		<view class="mask" v-if="current" @click="current = null" @touchmove.stop.prevent>
			<view class="dialog msg-dialog" @click.stop>
				<view class="dlg-head">
					<text class="dlg-title">消息详情</text>
					<text class="dlg-close" @click="current = null">✕</text>
				</view>
				<view class="row between msg-dialog-head">
					<view class="msg-ico" :class="typeTint(current.type)">{{ typeIcon(current.type) }}</view>
					<text class="tag" :class="typeClass(current.type)">{{ typeText(current.type) }}</text>
				</view>
				<view class="msg-dialog-title">{{ current.title }}</view>
				<view class="msg-dialog-body">{{ current.content }}</view>
				<view class="msg-time">{{ fmt(current.createdAt) }} · {{ agoText(current.createdAt) }}</view>
				<view class="dlg-foot">
					<button class="btn btn-ghost" :disabled="!hasPrev" @click="step(-1)">上一条</button>
					<button class="btn" @click="step(1)">{{ hasNext ? '下一条' : '知道了' }}</button>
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
	import { fmtTime, agoText } from '../../utils/format.js'
	import { loadPage, refreshPages } from '../../utils/paging.js'

	const TYPES = {
		APPLICATION: { text: '投递', cls: '', icon: '📮', tint: 't-blue' },
		INTERVIEW: { text: '面试', cls: 'tag-orange', icon: '🗓️', tint: 't-amber' },
		EVALUATION: { text: '评价', cls: 'tag-green', icon: '📝', tint: 't-green' }
	}

	export default {
		data() {
			return {
				filter: 'ALL',
				list: [],
				page: 1,
				size: 10,
				total: 0,
				hasMore: false,
				loading: false,
				// 弹窗里正在看的那条
				current: null
			}
		},
		computed: {
			shown() {
				return this.filter === 'UNREAD' ? this.list.filter(item => item.isRead === 0) : this.list
			},
			unreadCount() {
				return this.list.filter(item => item.isRead === 0).length
			},
			// 弹窗里“上一条 / 下一条”沿着当前列表走；按编号找而不是按对象找（列表刷新后对象会换成新的）
			currentIndex() {
				const list = this.shown
				return this.current ? list.findIndex(item => item.id === this.current.id) : -1
			},
			hasPrev() {
				return this.currentIndex > 0
			},
			hasNext() {
				return this.currentIndex >= 0 && this.currentIndex < this.shown.length - 1
			}
		},
		onShow() {
			if (!requireLogin()) return
			// 第一次进来显示骨架屏；看完一条消息返回时列表还在，就静默刷新，已读状态照常更新、滚动位置也不丢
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
			agoText,
			typeText(t) {
				return (TYPES[t] || {}).text || '系统'
			},
			typeClass(t) {
				return (TYPES[t] || {}).cls || 'tag-gray'
			},
			typeIcon(t) {
				return (TYPES[t] || {}).icon || '🔔'
			},
			typeTint(t) {
				return (TYPES[t] || {}).tint || 't-gray'
			},
			// 取某一页；加载、回到页面时的刷新都走它
			fetchPage(page) {
				return get('/biz/notifications/list', {
					page,
					size: this.size
				})
			},
			load(reset) {
				return loadPage(this, reset, this.fetchPage)
			},
			// 点一下：弹出这条消息的全文，顺手标记为已读
			read(item) {
				this.current = item
				this.markRead(item)
			},
			markRead(item) {
				if (item.isRead === 1) return
				put(`/biz/notifications/${item.id}/read`).then(() => {
					item.isRead = 1
				}).catch(() => {})
			},
			// 弹窗里翻到上一条 / 下一条；已经是最后一条（或者列表刷新后找不到它了）就关掉
			step(delta) {
				const list = this.shown
				const next = list[this.currentIndex + delta]
				if (!next) {
					this.current = null
					return
				}
				this.current = next
				this.markRead(next)
			},
			readAll() {
				put('/biz/notifications/read-all').then(() => {
					uni.showToast({ title: '已全部标记为已读', icon: 'none' })
					this.load(true)
				}).catch(() => {})
			}
		}
	}
</script>

<style>
	.msg-bar {
		gap: 10px;
		margin-bottom: 12px;
	}

	.msg-bar .btn {
		margin: 0;
		flex-shrink: 0;
	}

	.chip-n {
		margin-left: 4px;
		font-weight: 700;
		opacity: 0.75;
	}

	.msg {
		display: flex;
		align-items: flex-start;
		gap: 12px;
		padding: 16px;
	}

	.msg .msg-title {
		font-size: 15px;
		font-weight: 700;
		color: var(--ink-2);
	}

	/* 未读：左边一条品牌色竖线 + 浅底，标题加深 */
	.msg.unread {
		background: #f8f9ff;
		border-color: #dbe3ff;
	}

	.msg.unread::before {
		content: '';
		position: absolute;
		left: 0;
		top: 14px;
		bottom: 14px;
		width: 3px;
		border-radius: 0 3px 3px 0;
		background: var(--brand-gradient);
	}

	.msg.unread .msg-title {
		color: var(--ink);
	}

	.msg {
		position: relative;
	}

	.msg-ico {
		width: 40px;
		height: 40px;
		border-radius: 12px;
		display: flex;
		align-items: center;
		justify-content: center;
		font-size: 18px;
		flex-shrink: 0;
	}

	.t-blue { background: #eef2ff; }
	.t-green { background: #ecfdf5; }
	.t-amber { background: #fffbeb; }
	.t-gray { background: #f1f5f9; }

	.msg-main {
		min-width: 0;
	}

	.msg-head {
		align-items: flex-start;
		gap: 8px;
		margin-bottom: 2px;
	}

	.msg-type {
		margin: 0 0 0 6px;
		flex-shrink: 0;
	}

	.msg-content {
		font-size: 13px;
		color: var(--ink-2);
		line-height: 1.7;
	}

	.msg-time {
		font-size: 11.5px;
		color: var(--muted);
		margin-top: 4px;
	}

	.dot {
		width: 8px;
		height: 8px;
		background: var(--red);
		border-radius: 50%;
		margin-top: 6px;
		flex-shrink: 0;
		animation: pulseDot 1.6s ease infinite;
	}

	@keyframes pulseDot {
		0% { box-shadow: 0 0 0 0 rgba(239, 68, 68, 0.35); }
		70% { box-shadow: 0 0 0 6px rgba(239, 68, 68, 0); }
		100% { box-shadow: 0 0 0 0 rgba(239, 68, 68, 0); }
	}

	/* 消息详情弹窗 */
	.msg-dialog-head {
		margin-bottom: 12px;
	}

	.msg-dialog-title {
		font-size: 17px;
		font-weight: 700;
		color: var(--ink);
		line-height: 1.45;
	}

	.msg-dialog-body {
		margin-top: 8px;
		padding: 12px 14px;
		background: var(--fill);
		border-radius: 12px;
		font-size: 14px;
		color: var(--ink-2);
		line-height: 1.8;
		white-space: pre-wrap;
		word-break: break-all;
	}

	.msg-dialog .msg-time {
		margin-top: 10px;
	}

	.msg-dialog .dlg-foot {
		margin-top: 16px;
	}

	.msg-dialog .dlg-foot .btn {
		flex: 1;
	}
</style>
