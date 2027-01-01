<template>
	<view class="page">
		<view class="search-box">
			<text class="search-ico">🔍</text>
			<input class="search-input" v-model="keyword" placeholder="搜索姓名 / 技能 / 标签" confirm-type="search" @confirm="load(true)" />
			<button class="btn btn-small search-btn" @click="load(true)">搜索</button>
		</view>

		<view class="stagger" v-if="list.length">
			<view class="card talent-card" v-for="item in list" :key="item.id">
				<view class="t-head">
					<view class="avatar" :class="avatarTint(item.realName || item.seekerName)">{{ avatarText(item.realName || item.seekerName) }}</view>
					<view class="flex1">
						<view class="t-name">{{ item.realName || item.seekerName }}</view>
						<view class="t-sub" v-if="subLine(item)">{{ subLine(item) }}</view>
					</view>
					<text class="tiny">{{ fmtDate(item.createdAt) }} 加入</text>
				</view>

				<!-- 点一下复制联系方式 -->
				<view class="row wrap t-contact" v-if="item.seekerPhone || item.seekerEmail">
					<text class="tag tag-gray" v-if="item.seekerPhone" @click="copyText(item.seekerPhone)">📱 {{ item.seekerPhone }}</text>
					<text class="tag tag-gray" v-if="item.seekerEmail" @click="copyText(item.seekerEmail)">✉️ {{ item.seekerEmail }}</text>
				</view>
				<view class="row wrap">
					<text class="tag" v-for="s in skills(item.seekerSkills)" :key="s">{{ s }}</text>
				</view>
				<!-- HR 自己打的标签 -->
				<view class="row wrap" v-if="item.tags">
					<text class="tag tag-purple" v-for="t in skills(item.tags)" :key="t">{{ t }}</text>
				</view>
				<view class="quote" v-if="item.note">备注：{{ item.note }}</view>

				<!-- 编辑 -->
				<view class="sub-form anim-in" v-if="editId === item.id">
					<view class="label">标签（逗号分隔）</view>
					<input class="input" style="margin-bottom: 10px" v-model="editForm.tags" placeholder="如：Java,后端,3年经验" />
					<view class="label">备注</view>
					<input class="input" style="margin-bottom: 12px" v-model="editForm.note" placeholder="如：基础扎实，沟通好" />
					<view class="row gap-md">
						<button class="btn btn-small flex1" style="margin: 0" @click="saveEdit(item.id)">保存</button>
						<button class="btn btn-small btn-gray flex1" style="margin: 0" @click="editId = null">取消</button>
					</view>
				</view>

				<view class="t-acts" v-else>
					<button class="btn btn-small btn-plain" @click="startEdit(item)">编辑备注</button>
					<button class="btn btn-small btn-ghost" @click="remove(item.id)">移除</button>
				</view>
			</view>
		</view>

		<view class="empty card" v-if="!list.length && !loading">
			<view class="empty-ico">👥</view>
			<view class="empty-title">{{ keyword ? '没有找到匹配的候选人' : '人才库是空的' }}</view>
			<view class="empty-desc">{{ keyword ? '换个关键词试试' : '在候选人详情页可以把候选人加入人才库' }}</view>
			<button class="btn btn-small btn-plain" v-if="keyword" @click="clearSearch">清除搜索</button>
			<button class="btn btn-small" v-else @click="goApplications">去投递管理</button>
		</view>
		<view class="list-end" v-if="loading && !list.length">正在加载人才库…</view>

		<view class="load-more" v-if="hasMore" @click="load(false)">加载更多 ↓</view>
		<view class="list-end" v-else-if="list.length">— 共 {{ list.length }} 人 —</view>
		<!-- 智能助手：右下角悬浮入口 -->
		<assistant />
	</view>
</template>

<script>
	import { get, put, del } from '../../utils/request.js'
	import { requireLogin } from '../../utils/auth.js'
	import { fmtDate, skillList } from '../../utils/format.js'
	import { avatarText, avatarTint, copyText } from '../../utils/ui.js'
	import { loadPage, refreshPages } from '../../utils/paging.js'

	export default {
		data() {
			return {
				keyword: '',
				list: [],
				page: 1,
				size: 5,
				hasMore: false,
				total: 0,
				loading: false,
				editId: null,
				editForm: {
					tags: '',
					note: ''
				}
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
			if (this.hasMore && this.editId === null) this.load(false)
		},
		methods: {
			fmtDate,
			skills: skillList,
			avatarText,
			avatarTint,
			copyText,
			// 学历、学校、城市、经验，有哪项写哪项，没有的不占位
			subLine(item) {
				const parts = [item.education, item.school, item.city].filter(Boolean)
				if (item.workYears) parts.push(item.workYears + ' 年经验')
				return parts.join(' · ')
			},
			goApplications() {
				uni.navigateTo({ url: '/pages/hr/applications' })
			},
			clearSearch() {
				this.keyword = ''
				this.load(true)
			},
			// 取某一页，带上当前的筛选条件；加载、回到页面时的刷新都走它
			fetchPage(page) {
				return get('/biz/talents/list', {
					keyword: this.keyword,
					page,
					size: this.size
				})
			},
			load(reset) {
				return loadPage(this, reset, this.fetchPage)
			},
			startEdit(item) {
				this.editId = item.id
				this.editForm = {
					tags: item.tags || '',
					note: item.note || ''
				}
			},
			saveEdit(id) {
				put(`/biz/talents/${id}`, {
					tags: this.editForm.tags,
					note: this.editForm.note
				}).then(() => {
					this.editId = null
					uni.showToast({ title: '已保存', icon: 'success' })
					this.load(true)
				}).catch(() => {})
			},
			remove(id) {
				uni.showModal({
					title: '提示',
					content: '确定从人才库移除该候选人吗？',
					success: r => {
						if (r.confirm) {
							del(`/biz/talents/${id}`).then(() => {
								uni.showToast({ title: '已移除', icon: 'none' })
								this.load(true)
							}).catch(() => {})
						}
					}
				})
			}
		}
	}
</script>

<style>
	.t-head {
		display: flex;
		align-items: flex-start;
		gap: 12px;
	}

	.t-head .tiny {
		flex-shrink: 0;
		margin-top: 4px;
	}

	.t-name {
		font-size: 16px;
		font-weight: 700;
		color: var(--ink);
	}

	.t-sub {
		font-size: 12.5px;
		color: var(--ink-3);
		margin-top: 2px;
	}

	.t-contact {
		margin: 10px 0 4px;
	}

	.t-contact .tag {
		cursor: pointer;
	}

	.quote {
		font-size: 12.5px;
		color: var(--ink-3);
		background: var(--fill);
		border-left: 3px solid #ddd6fe;
		border-radius: 0 10px 10px 0;
		padding: 7px 12px;
		margin-top: 8px;
		line-height: 1.7;
	}

	.t-acts {
		display: flex;
		gap: 8px;
		margin-top: 12px;
		padding-top: 12px;
		border-top: 1px solid #f1f4f9;
	}

	.t-acts .btn {
		margin: 0;
	}
</style>
