<template>
	<view class="page">
		<view class="search-box">
			<text class="search-ico">🔍</text>
			<input class="search-input" v-model="keyword" placeholder="搜索候选人 / 技能 / 标签 / HR" confirm-type="search" @confirm="load(true)" />
			<button class="btn btn-small search-btn" @click="load(true)">搜索</button>
		</view>

		<view class="stagger" v-if="list.length">
			<!-- 一条人才库记录：哪位候选人、被哪家企业的哪位 HR 收藏 -->
			<view class="card" v-for="t in list" :key="t.id">
				<view class="talent-head">
					<view class="avatar" :class="avatarTint(t.seekerName)">{{ avatarText(t.seekerName) }}</view>
					<view class="flex1">
						<view class="rec-title">{{ candidate(t) }}</view>
						<view class="rec-sub">{{ [t.education, t.school].filter(Boolean).join(' · ') || '档案里还没填学校和学历' }}</view>
					</view>
				</view>
				<view class="rec-tags" v-if="skills(t.seekerSkills).length">
					<text class="tag" v-for="s in skills(t.seekerSkills)" :key="s">{{ s }}</text>
				</view>
				<view class="rec-lines" v-if="t.tags || t.note">
					<view class="rec-line" v-if="t.tags"><text class="rec-ico">🏷️</text><text class="flex1">{{ t.tags }}</text></view>
					<view class="rec-line" v-if="t.note"><text class="rec-ico">📝</text><text class="flex1">{{ t.note }}</text></view>
				</view>
				<view class="rec-foot">
					<text class="flex1">{{ t.companyName || '未关联企业' }} · HR {{ t.hrName || '—' }} 收藏</text>
					<text>{{ agoText(t.createdAt) }}</text>
				</view>
			</view>
		</view>

		<view class="empty card" v-if="!list.length && !loading">
			<view class="empty-ico">⭐</view>
			<view class="empty-title">{{ keyword ? '没有找到匹配的记录' : '人才库还是空的' }}</view>
			<view class="empty-desc">{{ keyword ? '换个关键词，或清除搜索看看全部' : '各企业的 HR 把候选人加入人才库后，记录会出现在这里' }}</view>
			<button class="btn btn-small btn-plain" v-if="keyword" @click="clearSearch">清除搜索</button>
		</view>
		<view class="list-end" v-if="loading && !list.length">正在加载人才库…</view>

		<view class="load-more" v-if="hasMore" @click="load(false)">加载更多 ↓</view>
		<view class="list-end" v-else-if="list.length">— 已经到底了 —</view>
		<!-- 智能助手：右下角悬浮入口 -->
		<assistant />
	</view>
</template>

<script>
	import { get } from '../../utils/request.js'
	import { requireLogin } from '../../utils/auth.js'
	import { skillList, agoText } from '../../utils/format.js'
	import { avatarText, avatarTint } from '../../utils/ui.js'
	import { loadPage, refreshPages } from '../../utils/paging.js'

	export default {
		data() {
			return {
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
			skills: skillList,
			agoText,
			avatarText,
			avatarTint,
			// 档案里有真实姓名时两个都写，方便对照
			candidate(t) {
				if (t.realName && t.realName !== t.seekerName) return t.realName + '（' + (t.seekerName || '—') + '）'
				return t.realName || t.seekerName || '—'
			},
			clearSearch() {
				this.keyword = ''
				this.load(true)
			},
			// 取某一页，带上搜索词；加载、回到页面时的刷新都走它
			fetchPage(page) {
				return get('/biz/admin/talents', {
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
	.talent-head {
		display: flex;
		align-items: center;
		gap: 12px;
	}
</style>
