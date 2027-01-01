<template>
	<view class="page">
		<!-- 顶部：问候、消息、四个快捷入口（带数量） -->
		<view class="hero-banner">
			<view class="hero-inner">
				<view class="hero-bar">
					<view class="hero-acts">
						<text class="hero-role">求职者</text>
						<!-- 大模型接入状态：连的是哪个模型，或者现在是本地规则；点一下看详情 -->
						<view class="ai-pill" :class="'ai-pill-' + aiStatus.level" @click="showAiStatus">
							<text class="ai-pill-text">{{ aiStatus.text }}</text>
						</view>
					</view>
					<view class="hero-acts">
						<view class="hero-pill" @click="go('/pages/common/messages')">
							<text class="pill-dot" v-if="unread"></text>🔔{{ unread ? unread + ' 条新消息' : '消息' }}
						</view>
						<view class="hero-logout" @click="logout">退出</view>
					</view>
				</view>
				<view class="row hero-user">
					<view class="hero-avatar">{{ avatarText(user.nickname || user.username) }}</view>
					<view class="hero-greet">
						<view class="hero-hello">你好，{{ user.nickname || user.username }} 👋</view>
						<view class="hero-sub">{{ greeting }}，向理想的岗位再靠近一点</view>
					</view>
				</view>
				<view class="hero-stats">
					<view class="hero-stat" @click="go('/pages/seeker/resume')">
						<view class="hs-ico">📄</view>
						<view class="hs-num num">{{ counts.resumes == null ? '·' : counts.resumes }}</view>
						<view class="hs-label">我的简历</view>
					</view>
					<view class="hero-stat" @click="go('/pages/seeker/applications')">
						<view class="hs-ico">📮</view>
						<view class="hs-num num">{{ counts.applications == null ? '·' : counts.applications }}</view>
						<view class="hs-label">我的投递</view>
					</view>
					<view class="hero-stat" @click="go('/pages/seeker/interviews')">
						<view class="hs-ico">🗓️</view>
						<view class="hs-num num">{{ counts.interviews == null ? '·' : counts.interviews }}</view>
						<view class="hs-label">我的面试</view>
					</view>
					<view class="hero-stat" @click="go('/pages/seeker/profile')">
						<view class="hs-ico">👤</view>
						<view class="hs-num num">···</view>
						<view class="hs-label">个人中心</view>
					</view>
				</view>
			</view>
		</view>

		<!-- 接下来的一场面试：有时效，放在岗位列表前面；没有待参加的面试时不显示 -->
		<view class="card iv-next card-click" v-if="nextInterview" @click="go('/pages/seeker/interviews')">
			<view class="date-tile">
				<view class="date-day num">{{ dayOf(nextInterview.interviewTime) }}</view>
				<view class="date-month">{{ monthOf(nextInterview.interviewTime) }}</view>
			</view>
			<view class="flex1 iv-next-main">
				<view class="row iv-next-head">
					<text class="iv-next-label">下一场面试</text>
					<text class="tag tag-dot tag-orange soon">{{ whenText(nextInterview.interviewTime) }}</text>
					<text class="tiny flex1 iv-next-more" v-if="upcomingCount > 1">之后还有 {{ upcomingCount - 1 }} 场</text>
				</view>
				<view class="iv-next-title">{{ nextInterview.jobTitle }}</view>
				<view class="iv-next-line">{{ nextInterview.type === 'OFFLINE' ? '📍 线下面试' : '💻 线上面试' }} · {{ nextInterview.companyName }}</view>
				<view class="iv-next-loc" v-if="nextInterview.location" @click.stop="copyText(nextInterview.location)">
					<text class="flex1">{{ nextInterview.location }}</text>
					<text class="copy-act">复制</text>
				</view>
			</view>
		</view>

		<view class="tabs">
			<view class="tab" :class="{ active: tab === 'all' }" @click="tab = 'all'">
				💼 全部岗位<text class="tab-count" v-if="total">{{ total }}</text>
			</view>
			<view class="tab" :class="{ active: tab === 'rec' }" @click="switchRec">✨ 智能推荐</view>
		</view>

		<!-- 全部岗位 -->
		<template v-if="tab === 'all'">
			<view class="search-box">
				<text class="search-ico">🔍</text>
				<input class="search-input" v-model="keyword" placeholder="搜索岗位名称 / 技能 / 公司" confirm-type="search"
					@confirm="doSearch" />
				<text class="search-clear" v-if="keyword" @click="clearSearch">✕</text>
				<button class="btn btn-small search-btn" @click="doSearch">搜索</button>
			</view>
			<!-- 职位类别快捷入口：一行排开，左右滑动；点一下只看这个类别 -->
			<scroll-view class="cat-scroll" scroll-x :show-scrollbar="false">
				<view class="cat-row">
					<view class="cat-tile" :class="{ active: !category }" @click="pickCategory('')">
						<view class="cat-ico">📂</view>
						<text class="cat-name">全部</text>
					</view>
					<view class="cat-tile" v-for="c in categories" :key="c" :class="{ active: category === c }" @click="pickCategory(c)">
						<view class="cat-ico">{{ catIcon(c) }}</view>
						<text class="cat-name">{{ c }}</text>
					</view>
				</view>
			</scroll-view>
			<!-- 城市：一行排开，左右滑动；最右是筛选入口，选了几项就标出来 -->
			<view class="filter-row">
				<scroll-view class="city-scroll" scroll-x :show-scrollbar="false">
					<text class="chip" :class="{ active: !city }" @click="pickCity('')">全部城市</text>
					<text class="chip" :class="{ active: city === c }" v-for="c in cities" :key="c" @click="pickCity(c)">{{ c }}</text>
				</scroll-view>
				<text class="chip filter-chip" :class="{ on: filterCount }" @click="openFilter">⚙ 筛选{{ filterCount ? ' · ' + filterCount : '' }}</text>
			</view>
			<!-- 已经生效的筛选：实心深色，和上面的城市、类别区分开；点一条取消一条 -->
			<view class="filter-chips" v-if="activeFilters.length">
				<text class="fchip" v-for="f in activeFilters" :key="f.key" @click="removeFilter(f.key)">{{ f.label }} ✕</text>
				<text class="link hist-clear" @click="clearFilters">清空筛选</text>
			</view>
			<!-- 最近搜过的词，点一下直接再搜 -->
			<view class="hot-words" v-if="history.length">
				<text class="hot-label">最近</text>
				<text class="chip" :class="{ active: keyword === word }" v-for="word in history" :key="word"
					@click="searchWord(word)">{{ word }}</text>
				<text class="link hist-clear" @click="clearHistory">清空</text>
			</view>
			<view class="hot-words">
				<text class="hot-label">热门</text>
				<text class="chip" :class="{ active: keyword === word }" v-for="word in hotWords" :key="word"
					@click="searchWord(word)">{{ word }}</text>
			</view>

			<view class="job-grid stagger">
				<template v-if="loading && !jobs.length">
					<view class="card skeleton-card" v-for="i in 4" :key="'sk' + i">
						<view class="skeleton" style="width: 55%; height: 18px; margin-bottom: 14px"></view>
						<view class="skeleton" style="width: 38%; height: 12px; margin-bottom: 18px"></view>
						<view class="skeleton" style="width: 92%; height: 12px; margin-bottom: 10px"></view>
						<view class="skeleton" style="width: 70%; height: 12px"></view>
					</view>
				</template>

				<view class="card job-card card-click" v-for="job in jobs" :key="job.id" @click="goDetail(job.id)">
					<view class="job-head">
						<view class="job-title"><text class="tag tag-green fresh" v-if="isFresh(job.createdAt)">新</text>{{ job.title }}</view>
						<view class="salary">{{ salary(job.salaryMin, job.salaryMax) }}</view>
					</view>
					<view class="job-company">
						<view class="avatar avatar-sm" :class="avatarTint(job.companyName)">{{ avatarText(job.companyName) }}</view>
						<text class="company-name">{{ job.companyName }}</text>
						<!-- 实习、兼职不是大多数，单独标出来；后面是职位类别 -->
						<view class="job-tags">
							<text class="tag tag-orange" v-if="job.jobType && job.jobType !== '全职'">{{ job.jobType }}</text>
							<text class="tag tag-gray" v-if="job.category">{{ job.category }}</text>
							<text class="tag tag-purple" v-if="job.companyNature">{{ job.companyNature }}</text>
						</view>
					</view>
					<view class="job-meta">
						<text class="meta-item">📍 {{ job.city || '不限' }}</text>
						<text class="meta-item">{{ job.jobType }}</text>
						<text class="meta-item">{{ job.educationReq }}</text>
						<text class="meta-item">{{ job.experienceReq }}</text>
					</view>
					<view class="row wrap skills">
						<text class="tag" v-for="s in skills(job.skills).slice(0, 5)" :key="s">{{ s }}</text>
					</view>
					<view class="job-foot">
						<text class="tiny">📮 {{ job.applicationCount || 0 }} 人投递 · 👀 {{ job.viewCount || 0 }} 次浏览 · {{ postedText(job.createdAt) }}</text>
						<text class="job-go">查看详情 ›</text>
					</view>
				</view>
			</view>

				<view class="empty" v-if="!jobs.length && !loading">
					<view class="empty-ico">{{ keyword || city || category || filterCount ? '🔍' : '📦' }}</view>
					<view class="empty-title">{{ keyword ? '没有找到匹配的岗位' : (filterCount ? '没有符合筛选条件的岗位' : (filteredName ? filteredName + '暂时没有在招岗位' : '暂无在招岗位')) }}</view>
					<view class="empty-desc">{{ keyword ? '换个关键词，或者清除筛选看看全部岗位' : (filterCount ? '放宽一点筛选条件，或者清除筛选' : (filteredName ? '看看其它城市或类别，或者清除筛选' : '稍后再来看看')) }}</view>
					<button class="btn btn-small btn-plain" v-if="keyword || city || category || filterCount" @click="clearFilter">{{ (city || category || filterCount) && !keyword ? '看全部岗位' : '清除筛选' }}</button>
				</view>
			</template>
			<view class="load-more" v-if="hasMore && tab === 'all'" @click="loadMore">加载更多岗位 ↓</view>
			<view class="list-end" v-else-if="jobs.length && tab === 'all'">— 已经到底了 —</view>

			<!-- 智能推荐 -->
			<template v-if="tab === 'rec'">
				<view class="banner">
					<view class="banner-ico">✨</view>
					<view class="flex1">
						<view class="banner-title">{{ aiModelTitle(recMeta.source, '岗位智能推荐', recMeta) }}</view>
						<view class="banner-desc">{{ recDesc }}</view>
						<!-- 推荐是怎么筛出来的：从多少个在招岗位里、按哪个技能方向选出了几个 -->
						<view class="banner-desc" v-if="recallText(recRecall)">{{ recallText(recRecall) }}</view>
						<!-- 这份推荐是刚才生成、放在缓存里的：想换一批就重新生成一次 -->
						<view class="row between center rec-foot" v-if="recs.length && recAgeText">
							<text class="tiny rec-age">{{ recAgeText }}</text>
							<text class="link rec-refresh" @click="refreshRec">{{ recRefreshing ? '正在重新生成…' : '换一批' }}</text>
						</view>
					</view>
				</view>

			<view class="job-grid" v-if="recLoading">
				<view class="card skeleton-card" v-for="i in 4" :key="i">
					<view class="skeleton" style="width: 50%; height: 18px; margin-bottom: 14px"></view>
					<view class="skeleton" style="width: 85%; height: 12px; margin-bottom: 10px"></view>
					<view class="skeleton" style="width: 95%; height: 32px; border-radius: 10px"></view>
				</view>
			</view>
			<view class="empty" v-else-if="recError">
				<view class="empty-ico">⚠️</view>
				<view class="empty-title">推荐暂时拿不到</view>
				<view class="empty-desc">{{ recError }}</view>
				<button class="btn btn-small btn-plain" @click="retryRec">重试</button>
			</view>

			<view class="job-grid stagger" v-else>
				<view class="card job-card rec-card card-click" v-for="item in recs" :key="item.jobId" @click="goDetail(item.jobId)">
					<view class="job-head">
						<view class="flex1">
							<view class="job-title">{{ item.title }}</view>
							<view class="rec-meta">📍 {{ item.city }} · {{ item.jobType }} · {{ salary(item.salaryMin, item.salaryMax) }}</view>
						</view>
						<view class="rec-score">
							<text class="rec-score-num num">{{ item.score }}</text><text class="rec-score-unit">分</text>
						</view>
					</view>
					<view class="bar-track rec-bar">
						<view class="bar-fill" :style="{ width: Math.min(100, item.score || 0) + '%' }"></view>
					</view>
					<view class="rec-reason">
						<text class="rec-ai" :class="{ 'rec-rule': recMeta.source === 'RULE' }">{{ aiLabel(recMeta.source) || '推荐' }}</text>
						<text class="flex1">{{ item.reason }}</text>
					</view>
					<view class="row wrap skills">
						<text class="tag" v-for="s in skills(item.skills).slice(0, 5)" :key="s">{{ s }}</text>
					</view>
				</view>
			</view>
			<view class="empty" v-if="!recs.length && !recLoading && !recError">
				<view class="empty-ico">✨</view>
				<view class="empty-title">暂无推荐</view>
				<view class="empty-desc">完善简历里的技能和经历，推荐会更准</view>
				<button class="btn btn-small btn-plain" @click="go('/pages/seeker/resume')">去完善简历</button>
			</view>
		</template>

		<!-- 筛选小窗：学历 / 工作年限 / 薪资范围 / 公司性质。每项后面是当前关键词、城市、类别下有多少个岗位，没有的不用点 -->
		<view class="mask sheet-mask" v-if="showFilter" @click="closeFilter" @touchmove.stop.prevent>
			<view class="sheet" @click.stop @touchmove.stop>
				<view class="dlg-head">
					<text class="dlg-title">筛选岗位</text>
					<text class="dlg-close" @click="closeFilter">✕</text>
				</view>
				<view class="sheet-sub">{{ filterPanel ? '当前范围内共 ' + filterPanel.total + ' 个在招岗位' : '正在统计各条件的岗位数…' }}</view>
				<scroll-view scroll-y class="sheet-body">
					<view class="fgroup" v-for="g in filterGroups" :key="g.key">
						<view class="fgroup-title">{{ g.title }}</view>
						<view class="chips">
							<text class="chip" :class="{ active: !draftFilters[g.key] }" @click="pickFilter(g.key, '')">不限</text>
							<text class="chip" v-for="o in g.options" :key="o.value"
								:class="{ active: draftFilters[g.key] === o.value, disabled: !o.count }" @click="pickFilter(g.key, o.value)">
								{{ o.label }}<text class="chip-count">{{ o.count }}</text>
							</text>
						</view>
					</view>
				</scroll-view>
				<view class="dlg-foot">
					<button class="btn btn-gray" @click="resetFilters">重置</button>
					<button class="btn flex1" @click="applyFilter">查看岗位</button>
				</view>
			</view>
		</view>

		<!-- 回到顶部：往下翻了一段才出现 -->
		<view class="back-top" v-if="showTop" @click="goTop">↑</view>
		<!-- 智能助手：右下角悬浮入口 -->
		<assistant />
	</view>
</template>

<script>
	import { get, getSilent, AI_TIMEOUT } from '../../utils/request.js'
	import { requireLogin, doLogout } from '../../utils/auth.js'
	import { salaryText, skillList, agoText, whenText, aiLabel, aiModelTitle, aiNote, recallText, aiStatusView, aiStatusDetail,
		generatedAgoText } from '../../utils/format.js'
	import { loadAiStatus } from '../../utils/ai-status.js'
	import { avatarText, avatarTint, copyText } from '../../utils/ui.js'
	import { loadPage, refreshPages } from '../../utils/paging.js'

	// 最近搜过的词存在本地，最多留这几个
	const HISTORY_KEY = 'jobSearchHistory'
	const HISTORY_MAX = 5
	// 发布不到这么多小时的岗位标“新”
	const FRESH_MS = 72 * 3600 * 1000
	// 筛选小窗里的四组条件；选项和各项的岗位数从 /biz/jobs/filters 取。LABELS 是接口没返回时的兜底文字
	const FILTER_GROUPS = [
		{ key: 'education', title: '学历', labels: { 不限: '无学历要求', 大专: '大专', 本科: '本科', 硕士: '硕士', 博士: '博士' } },
		{ key: 'experience', title: '工作年限', labels: { fresh: '在校生 / 应届生', year1: '一年以上', any: '无需经验' } },
		{ key: 'salary', title: '薪资范围', labels: { lt10: '10K 以下', '10-20': '10–20K', '20-30': '20–30K', gt30: '30K 以上' } },
		{ key: 'nature', title: '公司性质', labels: { 外资: '外资', 国企: '国企', 民营: '民营', 政府机关: '政府机关', 事业单位: '事业单位' } }
	]
	const emptyFilters = () => ({ education: '', experience: '', salary: '', nature: '' })
	// 职位类别快捷入口的图标
	const CAT_ICONS = {
		'后端开发': '⚙️', '前端开发': '🖥️', '算法': '🧠', '嵌入式': '🔌', '测试': '🧪', '运维/DevOps': '🛠️',
		'移动端': '📱', '数据分析': '📊', '大数据': '🗄️', '网络安全': '🔐', '游戏开发': '🎮', '产品经理': '📋',
		'基础软件': '🧩', '技术支持': '🎧', 'UI/UX设计': '🎨', '全栈开发': '🧑‍💻', '区块链': '⛓️', '网络工程': '🌐',
		'数据库/DBA': '🗃️', '技术管理': '👔'
	}
	// 快捷入口里这几个排在前面，其余的跟在后面
	const CAT_FIRST = ['后端开发', '前端开发', '算法', '移动端', '数据分析', '测试', '产品经理', 'UI/UX设计']

	export default {
		data() {
			return {
				user: {},
				tab: 'all',
				keyword: '',
				// 城市筛选，空串是不限
				city: '',
				cities: ['北京', '上海', '广州', '深圳', '杭州', '成都', '南京', '武汉'],
				// 职位类别筛选，空串是不限
				category: '',
				categories: [],
				// 筛选小窗：已经生效的四项（学历、工作年限、薪资、公司性质），空串是不限
				filters: emptyFilters(),
				// 小窗里正在选的值，点“查看岗位”才生效
				draftFilters: emptyFilters(),
				// 各条件在当前关键词、城市、类别下的岗位数
				filterPanel: null,
				showFilter: false,
				history: [],
				jobs: [],
				// 在招岗位总数，显示在“全部岗位”标签上
				total: 0,
				page: 1,
				size: 6,
				hasMore: false,
				loading: false,
				hotWords: ['Java', '前端', '算法', '数据', '实习'],
				recs: [],
				recLoading: false,
				recError: '',
				// 推荐结果的来源标记：source 为 MODEL 或 RULE
				recMeta: {},
				// 推荐的召回说明：技能方向、在招岗位总数、选出了几个
				recRecall: {},
				// 这份推荐是什么时候生成的、是不是从缓存里拿的；“换一批”时重新生成
				recGeneratedAt: 0,
				recCached: false,
				recRefreshing: false,
				// 大模型接入状态：胶囊上写模型名 / 本地规则 / 智能服务未运行
				aiStatus: {
					text: '',
					level: ''
				},
				aiStatusRaw: null,
				unread: 0,
				// 顶部四个入口上的数量；拿不到之前显示占位
				counts: {
					resumes: null,
					applications: null,
					interviews: null
				},
				// 面试列表，用来在首页提示下一场面试
				interviews: [],
				showTop: false
			}
		},
		computed: {
			greeting() {
				const hour = new Date().getHours()
				if (hour < 6) return '夜深了'
				if (hour < 12) return '上午好'
				if (hour < 14) return '中午好'
				if (hour < 18) return '下午好'
				return '晚上好'
			},
			// 还没参加的面试：已预约、并且开始不超过半小时
			upcoming() {
				const now = Date.now() - 30 * 60000
				return this.interviews.filter(i => i.status === 'SCHEDULED'
					&& new Date(String(i.interviewTime || '').replace(' ', 'T')).getTime() >= now)
			},
			// 最近的一场
			nextInterview() {
				return this.upcoming.length ? this.upcoming.reduce((a, b) => (a.interviewTime < b.interviewTime ? a : b)) : null
			},
			upcomingCount() {
				return this.upcoming.length
			},
			// 来源确定之前不提“大模型”，免得加载中就先替结果做了保证
			recDesc() {
				const note = aiNote(this.recMeta)
				if (note) return note
				return this.recMeta.source === 'MODEL'
					? '基于你的简历与技能画像，由大模型为你精准匹配岗位（分数越高越匹配）'
					: '基于你的简历与技能画像为你挑选岗位（分数越高越匹配）'
			},
			// 选了类别就报类别，否则报城市；都没有返回空串。列表为空时提示用
			filteredName() {
				return this.category || this.city || ''
			},
			// 筛选小窗里的四组条件，选项带上各自的岗位数
			filterGroups() {
				return FILTER_GROUPS.map(g => Object.assign({}, g, {
					options: this.filterPanel ? (this.filterPanel[g.key] || []) : []
				}))
			},
			// 已经生效的筛选，用接口给的文字显示；接口没返回过就用本地的文字
			activeFilters() {
				return FILTER_GROUPS.map(g => {
					const value = this.filters[g.key]
					if (!value) return null
					const option = this.filterPanel && (this.filterPanel[g.key] || []).find(o => o.value === value)
					return { key: g.key, label: option ? option.label : (g.labels[value] || value) }
				}).filter(Boolean)
			},
			filterCount() {
				return this.activeFilters.length
			},
			// 从缓存里拿的推荐写明是什么时候生成的；刚生成的什么都不写
			recAgeText() {
				return generatedAgoText(this.recGeneratedAt, this.recCached)
			}
		},
		onLoad() {
			const saved = uni.getStorageSync(HISTORY_KEY)
			this.history = Array.isArray(saved) ? saved.filter(w => typeof w === 'string' && w) : []
		},
		onShow() {
			const user = requireLogin('SEEKER')
			if (!user) return
			this.user = user
			if (!this.categories.length) this.loadCategories()
			// 第一次进来用骨架屏加载；从岗位详情返回时列表还在，就静默刷新已经加载的几页，不闪骨架屏、滚动位置也不丢
			if (this.jobs.length) refreshPages(this, this.fetchJobs, 'jobs')
			else this.loadJobs(true)
			this.loadUnread()
			this.loadCounts()
			this.loadAiStatus()
		},
		onHide() {
			this.showTop = false
		},
		onPullDownRefresh() {
			const done = () => uni.stopPullDownRefresh()
			Promise.all([this.loadJobs(true), this.loadUnread(), this.loadCounts()]).then(done, done)
		},
		// 往下翻到一半以上才显示“回到顶部”
		onPageScroll(e) {
			const show = e.scrollTop > 500
			if (show !== this.showTop) this.showTop = show
		},
		// 翻到底自动加载下一页
		onReachBottom() {
			if (this.tab === 'all' && this.hasMore) this.loadMore()
		},
		methods: {
			salary: salaryText,
			skills: skillList,
			aiLabel,
			aiModelTitle,
			recallText,
			avatarText,
			avatarTint,
			copyText,
			whenText,
			dayOf(t) {
				return t ? String(t).substring(8, 10) : '--'
			},
			monthOf(t) {
				return t ? String(t).substring(5, 7) + '月' : ''
			},
			// 发布不到三天的岗位标“新”
			isFresh(t) {
				const time = new Date(String(t || '').replace(' ', 'T')).getTime()
				return !isNaN(time) && Date.now() - time < FRESH_MS
			},
			// “3 小时前发布”“2 天前发布”；太久的直接写日期
			postedText(t) {
				const ago = agoText(t)
				return ago && /\d{4}-\d{2}-\d{2}/.test(ago) ? ago + ' 发布' : ago + '发布'
			},
			catIcon(c) {
				return CAT_ICONS[c] || '📦'
			},
			// 职位类别快捷入口：常用的几个排在前面
			loadCategories() {
				return get('/biz/jobs/categories').then(list => {
					const all = Array.isArray(list) ? list : []
					this.categories = CAT_FIRST.filter(c => all.includes(c)).concat(all.filter(c => !CAT_FIRST.includes(c)))
				}).catch(() => {})
			},
			// 取某一页岗位，带上当前的搜索词、城市、类别和筛选条件；加载、刷新都走它
			fetchJobs(page) {
				return get('/biz/jobs/list', Object.assign({
					keyword: this.keyword,
					city: this.city,
					category: this.category,
					page,
					size: this.size
				}, this.filters))
			},
			// reset：换筛选条件或点搜索，从第一页重新取；否则是“加载更多”
			loadJobs(reset) {
				return loadPage(this, reset, this.fetchJobs, 'jobs')
			},
			loadMore() {
				this.loadJobs(false)
			},
			// 点搜索按钮或键盘上的搜索
			doSearch() {
				const word = String(this.keyword || '').trim()
				this.keyword = word
				if (word) this.saveHistory(word)
				this.loadJobs(true)
			},
			// 点城市：再点一次已经选中的城市就回到全部
			pickCity(city) {
				const next = this.city === city ? '' : city
				if (next === this.city) return
				this.city = next
				this.loadJobs(true)
			},
			// 点类别：再点一次已经选中的类别就回到全部
			pickCategory(category) {
				const next = this.category === category ? '' : category
				if (next === this.category) return
				this.category = next
				this.loadJobs(true)
			},
			searchWord(word) {
				if (this.keyword === word) {
					this.keyword = ''
				} else {
					this.keyword = word
					this.saveHistory(word)
				}
				this.loadJobs(true)
			},
			clearSearch() {
				this.keyword = ''
				this.loadJobs(true)
			},
			clearFilter() {
				this.keyword = ''
				this.city = ''
				this.category = ''
				this.filters = emptyFilters()
				this.loadJobs(true)
			},
			// 打开筛选小窗：里面先显示已经生效的条件，再取各条件下的岗位数
			openFilter() {
				this.draftFilters = Object.assign({}, this.filters)
				this.showFilter = true
				this.loadFilterPanel()
			},
			closeFilter() {
				this.showFilter = false
			},
			// 各条件在当前关键词、城市、类别下有多少个岗位；拿不到时选项照样能点，只是不标数字
			loadFilterPanel() {
				return getSilent('/biz/jobs/filters', { keyword: this.keyword, city: this.city, category: this.category }).then(panel => {
					this.filterPanel = panel && typeof panel === 'object' ? panel : null
				}).catch(() => {})
			},
			// 小窗里点一项：再点一次已经选中的就回到“不限”；没有岗位的选项不用点
			pickFilter(key, value) {
				if (value) {
					const option = this.filterPanel && (this.filterPanel[key] || []).find(o => o.value === value)
					if (option && !option.count) return
				}
				this.draftFilters[key] = this.draftFilters[key] === value ? '' : value
			},
			resetFilters() {
				this.draftFilters = emptyFilters()
			},
			// 点“查看岗位”才生效，列表从第一页重新取
			applyFilter() {
				this.showFilter = false
				this.filters = Object.assign({}, this.draftFilters)
				this.loadJobs(true)
			},
			// 主页面上点一条词条：取消这一条
			removeFilter(key) {
				this.filters[key] = ''
				this.loadJobs(true)
			},
			clearFilters() {
				this.filters = emptyFilters()
				this.loadJobs(true)
			},
			// 最近搜过的词放在最前面，重复的只留一个
			saveHistory(word) {
				this.history = [word].concat(this.history.filter(w => w !== word)).slice(0, HISTORY_MAX)
				uni.setStorageSync(HISTORY_KEY, this.history)
			},
			clearHistory() {
				this.history = []
				uni.removeStorageSync(HISTORY_KEY)
			},
			switchRec() {
				this.tab = 'rec'
				if (this.recs.length || this.recLoading) return
				this.loadRec()
			},
			// 推荐拿不到时清掉旧状态再取一次
			retryRec() {
				this.recs = []
				this.recError = ''
				this.loadRec()
			},
			loadRec() {
				this.recLoading = true
				this.recError = ''
				get('/biz/jobs/recommend', undefined, { timeout: AI_TIMEOUT }).then(res => {
					this.recLoading = false
					this.recs = res.items || []
					this.recMeta = res.aiMeta || {}
					this.recRecall = res.recall || {}
					this.recGeneratedAt = res.generatedAt || 0
					this.recCached = !!res.cached
				}).catch(e => {
					this.recLoading = false
					this.recError = e.message || '获取推荐失败'
				})
			},
			// “换一批”：让后端重新生成一份推荐（半小时内再进来用的就是这一份）
			refreshRec() {
				if (this.recRefreshing) return
				this.recRefreshing = true
				get('/biz/jobs/recommend', { refresh: 1 }, { timeout: AI_TIMEOUT }).then(res => {
					this.recRefreshing = false
					this.recs = res.items || this.recs
					this.recMeta = res.aiMeta || this.recMeta
					this.recRecall = res.recall || this.recRecall
					this.recGeneratedAt = res.generatedAt || 0
					this.recCached = !!res.cached
				}).catch(e => {
					this.recRefreshing = false
					uni.showToast({ title: e.message || '换一批失败，请稍后再试', icon: 'none' })
				})
			},
			// 顶部的大模型状态胶囊：只看配置，不调用大模型
			loadAiStatus() {
				return loadAiStatus().then(status => {
					this.aiStatusRaw = status
					this.aiStatus = aiStatusView(status)
				})
			},
			showAiStatus() {
				uni.showModal({
					title: '大模型接入状态',
					content: aiStatusDetail(this.aiStatusRaw),
					showCancel: false
				})
			},
			loadUnread() {
				return get('/biz/notifications/unread-count').then(r => {
					this.unread = r.count || 0
				}).catch(() => {})
			},
			// 顶部入口上的数量只是辅助信息，拿不到就不显示数字
			loadCounts() {
				const put = (name, list) => {
					this.counts[name] = Array.isArray(list) ? list.length : null
				}
				const all = (request, name) => request.then(list => put(name, list)).catch(() => {
					put(name, null)
				})
				return Promise.all([
					all(get('/biz/resumes/my'), 'resumes'),
					all(get('/biz/applications/my'), 'applications'),
					get('/biz/interviews/my').then(list => {
						put('interviews', list)
						this.interviews = Array.isArray(list) ? list : []
					}).catch(() => {
						put('interviews', null)
					})
				])
			},
			go(url) {
				uni.navigateTo({ url })
			},
			goDetail(id) {
				uni.navigateTo({ url: '/pages/seeker/job-detail?id=' + id })
			},
			goTop() {
				uni.pageScrollTo({ scrollTop: 0, duration: 300 })
			},
			// 和个人中心、HR 工作台的退出一致：先确认，免得在顶栏上误触
			logout() {
				uni.showModal({
					title: '退出登录',
					content: '确定退出当前账号吗？',
					success: (r) => {
						if (r.confirm) doLogout()
					}
				})
			}
		}
	}
</script>

	<style>
	.hero-avatar {
		background: rgba(255, 255, 255, 0.18);
		border: 1px solid rgba(255, 255, 255, 0.3);
	}

	/* 接下来的一场面试 */
	.iv-next {
		display: flex;
		align-items: center;
		gap: 14px;
		padding: 14px;
	}

	.iv-next-main {
		min-width: 0;
	}

	.iv-next-head {
		align-items: center;
		gap: 8px;
	}

	.iv-next-label {
		font-size: 11.5px;
		color: var(--muted);
		letter-spacing: 0.5px;
	}

	.soon {
		margin: 0;
	}

	.iv-next-more {
		text-align: right;
	}

	.iv-next-title {
		font-size: 15px;
		font-weight: 700;
		color: var(--ink);
		margin-top: 3px;
		overflow: hidden;
		white-space: nowrap;
		text-overflow: ellipsis;
	}

	.iv-next-line {
		font-size: 12.5px;
		color: var(--ink-3);
		margin-top: 3px;
	}

	.iv-next-loc {
		display: flex;
		align-items: center;
		gap: 8px;
		font-size: 12.5px;
		color: var(--ink-2);
		background: var(--fill);
		border-radius: 10px;
		padding: 6px 10px;
		margin-top: 8px;
		line-height: 1.6;
		word-break: break-all;
	}

	/* 职位类别快捷入口：一行排开，放不下时左右滑动 */
	.cat-scroll {
		width: 100%;
		margin: -4px 0 12px;
		white-space: nowrap;
	}

	.cat-row {
		display: inline-flex;
		gap: 8px;
		padding: 2px 0 4px;
	}

	.cat-tile {
		flex-shrink: 0;
		width: 78px;
		display: flex;
		flex-direction: column;
		align-items: center;
		gap: 5px;
		padding: 10px 4px 8px;
		border-radius: 14px;
		background: rgba(255, 255, 255, 0.8);
		border: 1px solid transparent;
		cursor: pointer;
		transition: transform 0.18s var(--ease), box-shadow 0.18s var(--ease), border-color 0.18s var(--ease);
	}

	.cat-ico {
		width: 38px;
		height: 38px;
		border-radius: 12px;
		background: #fff;
		display: flex;
		align-items: center;
		justify-content: center;
		font-size: 18px;
		box-shadow: var(--shadow-sm);
	}

	.cat-name {
		font-size: 11.5px;
		color: var(--ink-2);
		white-space: nowrap;
	}

	.cat-tile.active {
		background: #fff;
		border-color: var(--brand-line);
		box-shadow: var(--shadow-md);
		transform: translateY(-2px);
	}

	.cat-tile.active .cat-name {
		color: var(--brand);
		font-weight: 700;
	}

	@media (hover: hover) {
		.cat-tile:hover {
			transform: translateY(-2px);
			box-shadow: var(--shadow-md);
		}
	}

	/* 城市快捷筛选：一行排开，放不下时左右滑动，不显示滚动条 */
	.filter-row {
		display: flex;
		align-items: center;
		gap: 8px;
		margin: -4px 0 12px;
	}

	.city-scroll {
		display: flex;
		overflow-x: auto;
		-webkit-overflow-scrolling: touch;
		scrollbar-width: none;
		margin: -4px 0 12px;
		padding: 2px 0;
	}

	.filter-row .city-scroll {
		flex: 1;
		min-width: 0;
		margin: 0;
	}

	/* 筛选入口：选了条件后变成实心深色，提醒现在列表是筛过的 */
	.filter-chip {
		flex-shrink: 0;
		padding: 5px 13px;
		font-size: 12px;
		background: rgba(255, 255, 255, 0.8);
	}

	.filter-chip.on {
		background: var(--ink);
		border-color: var(--ink);
		color: #fff;
		font-weight: 600;
	}

	/* 已生效的筛选词条：浅靛底、方角，和城市（品牌色胶囊）、类别（方块）都不一样；点一条取消一条 */
	.filter-chips {
		display: flex;
		align-items: center;
		flex-wrap: wrap;
		gap: 8px;
		margin: -6px 0 12px;
	}

	.fchip {
		padding: 4px 11px;
		border-radius: 8px;
		background: #eef2ff;
		border: 1px solid #c7d2fe;
		color: #4338ca;
		font-size: 12px;
		font-weight: 600;
		cursor: pointer;
	}

	.fchip:active {
		transform: scale(0.96);
	}

	.city-scroll::-webkit-scrollbar {
		display: none;
	}

	.city-scroll .chip {
		flex-shrink: 0;
		padding: 5px 13px;
		font-size: 12px;
		background: rgba(255, 255, 255, 0.8);
	}

	/* 热门搜索、最近搜索 */
	.hot-words {
		display: flex;
		align-items: center;
		flex-wrap: wrap;
		gap: 8px;
		margin: -6px 0 14px;
	}

	.hot-label {
		font-size: 12px;
		color: var(--muted);
		margin-right: 2px;
	}

	.hot-words .chip {
		padding: 4px 12px;
		font-size: 12px;
		background: rgba(255, 255, 255, 0.8);
	}

	/* 选中的城市、搜过的词用品牌色；不这么写的话上面的半透明白底会盖住全局的选中样式，变成白底白字 */
	.city-scroll .chip.active,
	.hot-words .chip.active {
		background: var(--brand);
		border-color: var(--brand);
		color: #fff;
		font-weight: 600;
	}

	.hist-clear {
		margin-left: auto;
		font-size: 12px;
		font-weight: 400;
		color: var(--muted);
	}

	.search-clear {
		color: var(--muted);
		font-size: 13px;
		padding: 0 6px 0 2px;
		cursor: pointer;
		flex-shrink: 0;
	}

	/* 筛选小窗：从底部弹出，点遮罩关闭 */
	.sheet-mask {
		align-items: flex-end;
		padding: 0;
	}

	.sheet {
		width: 100%;
		max-width: 720px;
		max-height: 84vh;
		display: flex;
		flex-direction: column;
		background: #fff;
		border-radius: 20px 20px 0 0;
		padding: 18px 18px calc(14px + env(safe-area-inset-bottom));
		box-sizing: border-box;
		box-shadow: 0 -20px 50px -20px rgba(15, 23, 42, 0.35);
		animation: sheetUp 0.28s var(--ease) backwards;
	}

	.sheet-sub {
		font-size: 12px;
		color: var(--muted);
		margin: -6px 0 10px;
	}

	.sheet-body {
		flex: 1;
		min-height: 0;
		max-height: 56vh;
	}

	.fgroup {
		margin-bottom: 14px;
	}

	.fgroup-title {
		font-size: 13.5px;
		font-weight: 700;
		color: var(--ink);
		margin-bottom: 8px;
	}

	/* 没有岗位的选项：变淡、不能点 */
	.chip.disabled {
		color: #cbd5e1;
		border-color: #e2e8f0;
		background: #f8fafc;
		cursor: default;
	}

	.chip-count {
		margin-left: 5px;
		font-size: 11px;
		opacity: 0.7;
	}

	@keyframes sheetUp {
		from {
			transform: translateY(40px);
			opacity: 0;
		}

		to {
			transform: translateY(0);
			opacity: 1;
		}
	}

	/* 推荐横幅的最后一行：左边是什么时候生成的，右边是换一批 */
	.rec-foot {
		margin-top: 8px;
	}

	.rec-age {
		opacity: 0.85;
	}

	.rec-refresh {
		font-size: 12px;
		text-decoration: underline;
		text-underline-offset: 3px;
	}

	/* 岗位卡片网格 */
	.job-grid {
		display: grid;
		grid-template-columns: 1fr;
		gap: 14px;
	}

	@media (min-width: 860px) {
		.job-grid {
			grid-template-columns: repeat(2, 1fr);
		}
	}

	.job-grid .card {
		margin-bottom: 0;
	}

	.skeleton-card {
		height: 190px;
	}

	.job-head {
		display: flex;
		justify-content: space-between;
		align-items: flex-start;
		gap: 10px;
	}

	.job-head .job-title {
		flex: 1;
		min-width: 0;
	}

	.job-company {
		display: flex;
		align-items: center;
		gap: 8px;
		margin-top: 12px;
	}

	.company-name {
		font-size: 13px;
		color: var(--ink-2);
		font-weight: 600;
		overflow: hidden;
		white-space: nowrap;
		text-overflow: ellipsis;
	}

	/* 发布不久的岗位，标题前面标“新” */
	.fresh {
		margin: 0 6px 0 0;
		padding: 0 6px;
		font-size: 10.5px;
		vertical-align: 1px;
	}

	/* 实习 / 兼职、职位类别，靠右排 */
	.job-tags {
		margin-left: auto;
		display: flex;
		gap: 6px;
		flex-shrink: 0;
	}

	.job-tags .tag {
		margin: 0;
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
		display: flex;
		align-items: center;
		justify-content: space-between;
		margin-top: 10px;
		padding-top: 10px;
		border-top: 1px dashed #eef1f6;
	}

	.job-go {
		font-size: 12px;
		color: var(--brand);
		font-weight: 600;
	}

	/* 推荐卡片 */
	.rec-meta {
		font-size: 12.5px;
		color: var(--ink-3);
		margin-top: 4px;
	}

	.rec-score {
		flex-shrink: 0;
		display: flex;
		align-items: baseline;
		background: var(--brand-soft);
		border-radius: 12px;
		padding: 4px 10px 5px;
	}

	.rec-score-num {
		font-size: 22px;
		color: var(--brand);
		line-height: 1.1;
	}

	.rec-score-unit {
		font-size: 11px;
		margin-left: 2px;
		color: #6d76c4;
	}

	.rec-bar {
		height: 6px;
		margin: 12px 0 2px;
	}

	.rec-reason {
		display: flex;
		align-items: flex-start;
		gap: 8px;
		font-size: 12.5px;
		color: #047857;
		background: var(--green-soft);
		border: 1px solid #d1fae5;
		border-radius: 10px;
		padding: 8px 10px;
		margin-top: 10px;
		line-height: 1.55;
	}

	.rec-ai {
		font-size: 10px;
		font-weight: 700;
		background: var(--green);
		color: #fff;
		border-radius: 4px;
		padding: 1px 5px;
		margin-top: 1px;
		flex-shrink: 0;
	}

	.rec-rule {
		background: #94a3b8;
	}
</style>
