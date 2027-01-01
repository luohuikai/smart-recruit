<template>
	<view class="page">
		<!-- 筛选吸顶：列表再长，切换状态也不用回到顶部 -->
		<view class="sticky-bar">
			<view class="tabs">
				<view class="tab" v-for="f in filters" :key="f.value" :class="{ active: status === f.value }" @click="changeStatus(f.value)">{{ f.label }}</view>
			</view>
		</view>

		<view class="stagger" v-if="list.length">
			<view class="card cand-card card-click" v-for="item in list" :key="item.id" @click="goDetail(item.id)">
				<view class="cand-head">
					<view class="avatar" :class="avatarTint(item.realName || item.seekerName)">{{ avatarText(item.realName || item.seekerName) }}</view>
					<view class="flex1 cand-info">
						<view class="cand-name">{{ item.realName || item.seekerName }}</view>
						<view class="cand-job">应聘 {{ item.jobTitle }}</view>
					</view>
					<text class="tag tag-dot" :class="statusClass(item.status)">{{ appStatus(item.status) }}</text>
				</view>

				<view class="row wrap cand-tags">
					<text class="tag tag-gray" v-if="item.education">{{ item.education }}</text>
					<text class="tag tag-gray" v-if="item.school">{{ item.school }}</text>
					<text class="tag" v-for="s in skills(item.seekerSkills).slice(0, 4)" :key="s">{{ s }}</text>
				</view>

				<view class="cand-foot">
					<!-- 匹配分：大模型算的高亮，规则算的、还在算的用灰色 -->
					<view class="score-badge" v-if="item.matchScore != null" :class="{ 'score-rule': item.matchSource !== 'MODEL' }">{{ matchText(item.matchSource, item.matchScore) }}</view>
					<view class="score-badge score-pending" v-else-if="pending(item)">匹配分计算中</view>
					<text class="tiny">{{ timeText(item.createdAt) }}</text>
					<text class="cand-go">查看详情 ›</text>
				</view>
			</view>
		</view>

		<view class="empty card" v-if="!list.length && !loading">
			<view class="empty-ico">📥</view>
			<view class="empty-title">{{ status ? '这个状态下没有投递' : '还没有收到投递' }}</view>
			<view class="empty-desc">{{ status ? '换个状态看看' : '岗位发布后，求职者的投递会出现在这里' }}</view>
			<button class="btn btn-small btn-plain" v-if="status" @click="changeStatus('')">看全部</button>
			<button class="btn btn-small" v-else @click="goJobs">去发布岗位</button>
		</view>
		<view class="list-end" v-if="loading && !list.length">正在加载投递…</view>

		<view class="load-more" v-if="hasMore" @click="load(false)">加载更多 ↓</view>
		<view class="list-end" v-else-if="list.length">— 共 {{ list.length }} 份投递 —</view>
		<!-- 智能助手：右下角悬浮入口 -->
		<assistant />
	</view>
</template>

<script>
	import { get } from '../../utils/request.js'
	import { requireLogin } from '../../utils/auth.js'
	import { agoText, appStatusText, statusClass, matchScoreText, matchPending, skillList } from '../../utils/format.js'
	import { avatarText, avatarTint } from '../../utils/ui.js'
	import { loadPage, refreshPages } from '../../utils/paging.js'

	export default {
		data() {
			return {
				status: '',
				filters: [
					{ value: '', label: '全部' },
					{ value: 'SUBMITTED', label: '待处理' },
					{ value: 'INTERVIEWING', label: '面试中' },
					{ value: 'OFFER', label: '已录用' },
					{ value: 'REJECTED', label: '不合适' }
				],
				list: [],
				page: 1,
				size: 8,
				hasMore: false,
				total: 0,
				loading: false
			}
		},
		onShow() {
			if (!requireLogin('HR')) return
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
			// “刚刚投递”或“投递于 3 小时前”
			timeText(t) {
				const text = agoText(t)
				return text === '刚刚' ? '刚刚投递' : '投递于 ' + text
			},
			appStatus: appStatusText,
			statusClass,
			matchText: matchScoreText,
			pending: matchPending,
			skills: skillList,
			avatarText,
			avatarTint,
			changeStatus(s) {
				this.status = s
				this.load(true)
			},
			goJobs() {
				uni.navigateTo({ url: '/pages/hr/jobs' })
			},
			// 取某一页，带上当前的筛选条件；加载、回到页面时的刷新都走它
			fetchPage(page) {
				return get('/biz/applications/hr/list', {
					status: this.status,
					page,
					size: this.size
				})
			},
			load(reset) {
				return loadPage(this, reset, this.fetchPage)
			},
			goDetail(id) {
				uni.navigateTo({
					url: '/pages/hr/applicant-detail?id=' + id
				})
			}
		}
	}
</script>

<style>
	.cand-head {
		display: flex;
		align-items: center;
		gap: 12px;
	}

	.cand-info {
		min-width: 0;
	}

	.cand-name {
		font-size: 16px;
		font-weight: 700;
		color: var(--ink);
	}

	.cand-job {
		font-size: 12.5px;
		color: var(--ink-3);
		margin-top: 2px;
	}

	.cand-head .tag {
		margin: 0 0 0 6px;
		flex-shrink: 0;
	}

	.cand-tags {
		margin-top: 10px;
	}

	.cand-foot {
		display: flex;
		align-items: center;
		gap: 8px 12px;
		margin-top: 8px;
		padding-top: 10px;
		border-top: 1px dashed #eef1f6;
	}

	.cand-foot .score-badge {
		margin-right: 0;
	}

	.cand-go {
		margin-left: auto;
		font-size: 12.5px;
		font-weight: 600;
		color: var(--brand);
	}
</style>
