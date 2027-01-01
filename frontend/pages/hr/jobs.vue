<template>
	<view class="page">
		<view class="sticky-bar">
			<view class="tabs">
				<view class="tab" v-for="f in filters" :key="f.value" :class="{ active: filter === f.value }" @click="changeFilter(f.value)">{{ f.label }}</view>
			</view>
		</view>

		<!-- 岗位表单：发布 / 编辑 -->
		<view class="card form-card anim-in" v-if="showForm">
			<view class="card-head">
				<view class="section-title"><text class="sec-bar"></text>{{ editingId ? '编辑岗位' : '发布新岗位' }}</view>
				<text class="tag tag-gray" v-if="editingId">ID {{ editingId }}</text>
			</view>

			<view class="form-grid">
				<view class="field">
					<view class="label req">岗位名称</view>
					<input class="input" v-model="form.title" placeholder="如：Java后端开发工程师" />
				</view>
				<!-- 职位类别：推荐时先按求职者的技能方向筛岗位，靠的就是它 -->
				<view class="field">
					<view class="label">职位类别</view>
					<picker :range="categoryOptions" @change="pickCategory">
						<view class="input picker">{{ form.category || '请选择（不选时按岗位技能推断）' }}<text class="picker-caret">▾</text></view>
					</picker>
				</view>
				<view class="field">
					<view class="label">工作城市</view>
					<input class="input" v-model="form.city" placeholder="如：杭州" />
				</view>
				<view class="field">
					<view class="label">招聘人数</view>
					<input class="input" v-model="form.headcount" type="number" placeholder="人数" />
				</view>
				<view class="field">
					<view class="label">薪资下限（K/月）</view>
					<input class="input" v-model="form.salaryMin" type="number" placeholder="如：10" />
				</view>
				<view class="field">
					<view class="label">薪资上限（K/月）</view>
					<input class="input" v-model="form.salaryMax" type="number" placeholder="如：20" />
				</view>
				<view class="field">
					<view class="label">工作类型</view>
					<picker :range="jobTypes" @change="e => form.jobType = jobTypes[e.detail.value]">
						<view class="input picker">{{ form.jobType }}<text class="picker-caret">▾</text></view>
					</picker>
				</view>
				<view class="field">
					<view class="label">学历要求</view>
					<picker :range="educations" @change="e => form.educationReq = educations[e.detail.value]">
						<view class="input picker">{{ form.educationReq }}<text class="picker-caret">▾</text></view>
					</picker>
				</view>
				<view class="field">
					<view class="label">经验要求</view>
					<picker :range="experiences" @change="e => form.experienceReq = experiences[e.detail.value]">
						<view class="input picker">{{ form.experienceReq }}<text class="picker-caret">▾</text></view>
					</picker>
				</view>
				<view class="field">
					<view class="label">发布状态</view>
					<picker :range="statusLabels" @change="e => form.status = statusList[e.detail.value].value">
						<view class="input picker">{{ jobStatus(form.status) }}<text class="picker-caret">▾</text></view>
					</picker>
				</view>
			</view>
			<view class="field">
				<view class="label">技能标签（逗号分隔）</view>
				<input class="input" v-model="form.skills" placeholder="如: Java,Spring Boot,MySQL" />
				<view class="skill-preview" v-if="skills(form.skills).length">
					<text class="tag" v-for="s in skills(form.skills)" :key="s">{{ s }}</text>
				</view>
			</view>
			<view class="field">
				<view class="label">岗位职责</view>
				<textarea class="textarea" v-model="form.description" placeholder="岗位职责描述" />
			</view>
			<view class="field">
				<view class="label">任职要求</view>
				<textarea class="textarea" v-model="form.requirements" placeholder="任职要求" />
			</view>

			<!-- 岗位介绍：可以自己写，也可以让 AI 按上面填的内容整理；求职者在详情页最先看到的是这几块 -->
			<view class="sub-form">
				<view class="row between" style="margin-bottom: 8px">
					<view class="sub-title">岗位介绍</view>
					<button class="btn btn-small btn-plain" :loading="generating" @click="generateDetail">✨ AI 整理岗位介绍</button>
				</view>
				<view class="notice notice-gray" v-if="draftNote">
					<text class="notice-ico">{{ form.detailSource === 'RULE' ? 'ℹ️' : (generating ? '⏳' : '✨') }}</text>{{ draftNote }}
				</view>
				<view class="hint" v-else>点上面的按钮，让 AI 按已填的岗位内容整理；也可以直接自己写。全部留空时详情页只显示岗位职责和任职要求</view>
				<view class="sub-label">职位亮点（每行一条，最多 5 条）</view>
				<textarea class="textarea" v-model="form.highlights" :maxlength="400" @input="touchDetail" placeholder="如：招聘 SaaS 平台后端开发" />
				<view class="sub-label">关键词（用逗号分隔，最多 8 个）</view>
				<input class="input" v-model="form.keywords" @input="touchDetail" placeholder="如：Java, Spring Boot, 微服务" />
				<view class="sub-label">我们在找谁？（一两句话，说明要找什么样的人）</view>
				<textarea class="textarea" v-model="form.lookingFor" :maxlength="300" @input="touchDetail" />
				<view class="sub-label">关键职责（每行一条，最多 5 条）</view>
				<textarea class="textarea" v-model="form.responsibilities" :maxlength="400" @input="touchDetail" />
			</view>

			<view class="row form-foot">
				<button class="btn flex1" :loading="saving" @click="save">{{ editingId ? '保存修改' : '发布岗位' }}</button>
				<button class="btn btn-gray flex1" @click="closeForm">取消</button>
			</view>
		</view>

		<view class="stagger" v-if="list.length">
			<view class="card job-card" v-for="job in list" :key="job.id">
				<view class="row between job-head">
					<view class="job-title">
						<text class="tag tag-gray job-cat" v-if="job.category">{{ job.category }}</text>{{ job.title }}
					</view>
					<text class="tag tag-dot" :class="statusClass(job.status)">{{ jobStatus(job.status) }}</text>
				</view>
				<view class="salary">{{ salary(job.salaryMin, job.salaryMax) }}<text class="salary-unit"> / 月</text></view>
				<view class="job-meta">
					<text class="meta-item">📍 {{ job.city || '不限' }}</text>
					<text class="meta-item">{{ job.jobType }}</text>
					<text class="meta-item">{{ job.educationReq }}</text>
					<text class="meta-item">{{ job.experienceReq }}</text>
					<text class="meta-item">👥 招 {{ job.headcount }} 人</text>
				</view>
				<view class="row wrap skills" v-if="job.skills">
					<text class="tag" v-for="s in skills(job.skills).slice(0, 6)" :key="s">{{ s }}</text>
				</view>
				<view class="job-foot">
					<text class="tiny">👀 {{ job.viewCount || 0 }} 次浏览<text v-if="job.detailSource === 'MODEL'"> · 岗位介绍由 AI 整理</text></text>
				</view>
				<view class="row job-acts">
					<button class="btn btn-small btn-plain" @click="openEdit(job)">编辑</button>
					<button class="btn btn-small" :class="job.status === 'PUBLISHED' ? 'btn-gray' : ''" @click="toggle(job)">{{ job.status === 'PUBLISHED' ? '关闭岗位' : '发布上架' }}</button>
				</view>
			</view>
		</view>

		<view class="empty card" v-if="!list.length && !loading">
			<view class="empty-ico">💼</view>
			<view class="empty-title">{{ filter === 'ALL' ? '还没有发布岗位' : '这个状态下没有岗位' }}</view>
			<view class="empty-desc">{{ filter === 'ALL' ? '发布第一个岗位，求职者才能看到并投递' : '换个状态看看' }}</view>
			<button class="btn btn-small" v-if="filter === 'ALL'" @click="openCreate">发布第一个岗位</button>
			<button class="btn btn-small btn-plain" v-else @click="changeFilter('ALL')">看全部</button>
		</view>
		<view class="list-end" v-if="loading && !list.length">正在加载岗位…</view>

		<view class="load-more" v-if="hasMore" @click="load(false)">加载更多 ↓</view>
		<view class="list-end" v-else-if="list.length">— 共 {{ list.length }} 个岗位 —</view>

		<!-- 悬浮的发布按钮：列表再长也随手能点 -->
		<view class="fab" v-if="!showForm" @click="openCreate">＋ 发布岗位</view>
		<!-- 智能助手：右下角悬浮入口 -->
		<assistant />
	</view>
</template>

<script>
	import { get, post, put, AI_TIMEOUT } from '../../utils/request.js'
	import { requireLogin } from '../../utils/auth.js'
	import { salaryText, statusClass, jobStatusText, skillList, detailDraftNote, detailLabel } from '../../utils/format.js'
	import { loadPage, refreshPages } from '../../utils/paging.js'

	export default {
		data() {
			return {
				filter: 'ALL',
				filters: [
					{ value: 'ALL', label: '全部' },
					{ value: 'PUBLISHED', label: '招聘中' },
					{ value: 'CLOSED', label: '已关闭' },
					{ value: 'DRAFT', label: '草稿' }
				],
				list: [],
				page: 1,
				size: 5,
				hasMore: false,
				total: 0,
				loading: false,
				showForm: false,
				editingId: null,
				saving: false,
				jobTypes: ['全职', '实习', '兼职'],
				educations: ['不限', '大专', '本科', '硕士', '博士'],
				experiences: ['不限', '1年以内', '1-3年', '3-5年', '5年以上'],
				statusList: [
					{ label: '招聘中', value: 'PUBLISHED' },
					{ label: '已关闭', value: 'CLOSED' },
					{ label: '草稿', value: 'DRAFT' }
				],
				// 职位类别列表从接口拿，和推荐召回用的是同一份
				categories: [],
				// “AI 整理岗位介绍”进行中；draftNote 是整理之后的提示
				generating: false,
				draftNote: '',
				// AI 整理的结果填进表单时不当作 HR 的手动修改
				filling: false,
				form: {}
			}
		},
		computed: {
			statusLabels() {
				return this.statusList.map(s => s.label)
			},
			categoryOptions() {
				return ['不选'].concat(this.categories)
			}
		},
		onShow() {
			if (!requireLogin('HR')) return
			// 第一次进来显示骨架屏；从别的页面返回时列表还在，就静默刷新，不闪骨架屏、滚动位置也不丢
			if (this.list.length) refreshPages(this, this.fetchPage)
			else this.load(true)
			if (!this.categories.length) {
				get('/biz/jobs/categories').then(list => {
					this.categories = list || []
				}).catch(() => {})
			}
		},
		onPullDownRefresh() {
			const done = () => uni.stopPullDownRefresh()
			this.load(true).then(done, done)
		},
		onReachBottom() {
			if (this.hasMore && !this.showForm) this.load(false)
		},
		methods: {
			salary: salaryText,
			statusClass,
			jobStatus: jobStatusText,
			skills: skillList,
			pickCategory(e) {
				const index = Number(e.detail.value)
				this.form.category = index > 0 && this.categories[index - 1] ? this.categories[index - 1] : ''
			},
			emptyForm() {
				return {
					title: '',
					category: '',
					city: '',
					salaryMin: '',
					salaryMax: '',
					jobType: '全职',
					educationReq: '本科',
					experienceReq: '1-3年',
					headcount: '1',
					skills: '',
					description: '',
					requirements: '',
					highlights: '',
					keywords: '',
					lookingFor: '',
					responsibilities: '',
					// 岗位介绍的来源：AI 整理且没改过时是 MODEL / RULE，自己写的或改过的是空串
					detailSource: '',
					status: 'PUBLISHED'
				}
			},
			// 一行一条的输入（亮点、职责）变成数组；关键词按逗号拆
			lines(text) {
				return String(text || '').split(/\r?\n/).map(s => s.trim()).filter(Boolean)
			},
			payload() {
				return {
					title: this.form.title,
					category: this.form.category,
					city: this.form.city,
					salaryMin: this.form.salaryMin ? Number(this.form.salaryMin) : 0,
					salaryMax: this.form.salaryMax ? Number(this.form.salaryMax) : 0,
					jobType: this.form.jobType,
					educationReq: this.form.educationReq,
					experienceReq: this.form.experienceReq,
					headcount: this.form.headcount ? Number(this.form.headcount) : 1,
					skills: this.form.skills,
					description: this.form.description,
					requirements: this.form.requirements,
					highlights: this.lines(this.form.highlights),
					keywords: skillList(this.form.keywords),
					lookingFor: this.form.lookingFor,
					responsibilities: this.lines(this.form.responsibilities),
					status: this.form.status,
					detailSource: this.form.detailSource
				}
			},
			// 让 AI 按当前表单里的岗位内容整理出岗位介绍，填进表单；保存仍要 HR 自己点
			generateDetail() {
				if (this.generating) return
				if (!this.form.title && !this.form.description && !this.form.requirements) {
					uni.showToast({ title: '请先填写岗位名称、职责或要求', icon: 'none' })
					return
				}
				this.generating = true
				this.draftNote = '正在整理岗位亮点、关键词和关键职责…'
				post('/biz/jobs/detail/ai', this.payload(), { timeout: AI_TIMEOUT }).then(res => {
					this.generating = false
					const has = (res.highlights || []).length || (res.keywords || []).length || res.lookingFor || (res.responsibilities || []).length
					this.filling = true
					this.form.highlights = (res.highlights || []).join('\n')
					this.form.keywords = (res.keywords || []).join(', ')
					this.form.lookingFor = res.lookingFor || ''
					this.form.responsibilities = (res.responsibilities || []).join('\n')
					this.form.detailSource = has ? ((res.aiMeta || {}).source || '') : ''
					this.$nextTick(() => { this.filling = false })
					this.draftNote = detailDraftNote(res.aiMeta) || '没有整理出内容，请自己填写'
				}).catch(() => {
					this.generating = false
					this.draftNote = ''
				})
			},
			// HR 动了整理结果里的任何一项：保存后按修改后的内容显示，不再标成 AI 整理
			touchDetail() {
				if (this.filling || !this.form.detailSource) return
				this.form.detailSource = ''
				this.draftNote = '你修改了整理结果，保存后按修改后的内容显示，不再标成 AI 整理'
			},
			changeFilter(f) {
				this.filter = f
				this.load(true)
			},
			// 取某一页，带上当前的筛选条件；加载、回到页面时的刷新都走它
			fetchPage(page) {
				return get('/biz/jobs/my', {
					status: this.filter === 'ALL' ? '' : this.filter,
					page,
					size: this.size
				})
			},
			load(reset) {
				return loadPage(this, reset, this.fetchPage)
			},
			openCreate() {
				this.editingId = null
				this.form = this.emptyForm()
				this.draftNote = ''
				this.openForm()
			},
			openEdit(job) {
				this.editingId = job.id
				this.form = {
					title: job.title || '',
					category: job.category || '',
					city: job.city || '',
					salaryMin: job.salaryMin != null ? String(job.salaryMin) : '',
					salaryMax: job.salaryMax != null ? String(job.salaryMax) : '',
					jobType: job.jobType || '全职',
					educationReq: job.educationReq || '不限',
					experienceReq: job.experienceReq || '不限',
					headcount: job.headcount != null ? String(job.headcount) : '1',
					skills: job.skills || '',
					description: job.description || '',
					requirements: job.requirements || '',
					highlights: (job.highlights || []).join('\n'),
					keywords: (job.keywords || []).join(', '),
					lookingFor: job.lookingFor || '',
					responsibilities: (job.responsibilities || []).join('\n'),
					detailSource: job.detailSource || '',
					status: job.status || 'PUBLISHED'
				}
				this.draftNote = job.detailSource
					? '这份岗位介绍是' + detailLabel(job.detailSource) + '的；改动任何一项后保存，会按你改后的内容显示'
					: ''
				this.openForm()
			},
			openForm() {
				this.showForm = true
				uni.pageScrollTo({ scrollTop: 0, duration: 200 })
			},
			closeForm() {
				this.showForm = false
			},
			save() {
				if (!this.form.title) {
					uni.showToast({ title: '请填写岗位名称', icon: 'none' })
					return
				}
				if (this.saving) return
				const payload = this.payload()
				this.saving = true
				const req = this.editingId ?
					put(`/biz/jobs/${this.editingId}`, payload) :
					post('/biz/jobs', payload)
				req.then(() => {
					this.saving = false
					this.showForm = false
					uni.showToast({ title: this.editingId ? '修改成功' : '发布成功', icon: 'success' })
					this.load(true)
				}).catch(() => {
					this.saving = false
				})
			},
			toggle(job) {
				const target = job.status === 'PUBLISHED' ? 'CLOSED' : 'PUBLISHED'
				put(`/biz/jobs/${job.id}/status`, { status: target }).then(() => {
					uni.showToast({ title: target === 'PUBLISHED' ? '已发布上架' : '已关闭岗位', icon: 'none' })
					this.load(true)
				}).catch(() => {})
			}
		}
	}
</script>

<style>
	.form-card {
		border-color: var(--brand-line);
		box-shadow: var(--shadow-md);
	}

	.form-card .textarea {
		margin-bottom: 0;
	}

	.skill-preview {
		margin-top: 8px;
	}

	.sub-form .textarea {
		background: #fff;
	}

	.form-foot {
		gap: 10px;
		margin-top: 16px;
	}

	.form-foot .btn {
		margin: 0;
	}

	.job-head {
		align-items: flex-start;
		gap: 8px;
	}

	.job-head .job-title {
		flex: 1;
		min-width: 0;
		line-height: 1.9;
	}

	.job-head .tag {
		margin-bottom: 0;
		flex-shrink: 0;
	}

	.job-cat {
		vertical-align: middle;
	}

	.salary {
		margin-top: 6px;
	}

	.salary-unit {
		font-size: 12px;
		font-weight: 500;
		color: #fb923c;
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

	.skills {
		margin-top: 8px;
	}

	.job-foot {
		margin-top: 8px;
		padding-top: 10px;
		border-top: 1px dashed #eef1f6;
	}

	.job-acts {
		gap: 8px;
		margin-top: 10px;
	}

	.job-acts .btn {
		margin: 0;
	}
</style>
