<template>
	<view class="page detail-page" v-if="job">
		<view class="detail-layout">
			<!-- 左列：岗位信息 -->
			<view class="detail-main">
				<view class="card job-hero">
					<view class="hero-head">
						<view class="flex1">
							<view class="detail-title">{{ job.title }}</view>
							<view class="detail-salary">{{ salary(job.salaryMin, job.salaryMax) }}<text class="salary-unit"> / 月</text></view>
						</view>
						<view class="applied-badge" v-if="job.applied">✓ 已投递</view>
					</view>
					<view class="detail-meta">
						<text class="meta-pill">📍 {{ job.city || '城市不限' }}</text>
						<text class="meta-pill">💼 {{ job.jobType }}</text>
						<text class="meta-pill">🎓 {{ job.educationReq }}</text>
						<text class="meta-pill">⏳ {{ job.experienceReq }}</text>
						<text class="meta-pill">👥 招 {{ job.headcount }} 人</text>
					</view>
					<view class="row wrap skills">
						<text class="tag" v-for="s in skills(job.skills)" :key="s">{{ s }}</text>
					</view>
					<view class="detail-foot">
						<text v-if="job.applicationCount != null">📮 {{ job.applicationCount }} 人投递<text v-if="job.recentApplicationCount"> · 近 7 日 {{ job.recentApplicationCount }} 人</text></text>
						<text>👀 {{ job.viewCount || 0 }} 次浏览</text>
						<text>🕐 {{ date(job.createdAt) }} 发布</text>
					</view>
				</view>

				<!-- 岗位介绍：职位亮点、关键词、我们在找谁、关键职责。HR 手填或 AI 整理的，没有时不显示这张卡片 -->
				<view class="card" v-if="hasDetail">
					<view class="card-head">
						<view class="section-title"><text class="sec-bar"></text>岗位介绍</view>
						<text class="tag tag-gray" v-if="detailLabel(job.detailSource)">{{ detailLabel(job.detailSource) }}</text>
					</view>
					<view class="detail-note">{{ detailNote(job.detailSource) }}</view>

					<view class="detail-block" v-if="job.highlights && job.highlights.length">
						<view class="sub-title">职位亮点</view>
						<view class="highlight" v-for="(h, i) in job.highlights" :key="i">
							<text class="highlight-mark">✦</text><text class="flex1">{{ h }}</text>
						</view>
					</view>

					<view class="detail-block" v-if="job.keywords && job.keywords.length">
						<view class="sub-title">关键词</view>
						<view class="row wrap">
							<text class="tag tag-keyword" v-for="k in job.keywords" :key="k">{{ k }}</text>
						</view>
					</view>

					<view class="detail-block" v-if="job.lookingFor">
						<view class="sub-title">我们在找谁？</view>
						<view class="pre-wrap body-text">{{ job.lookingFor }}</view>
					</view>

					<view class="detail-block" v-if="job.responsibilities && job.responsibilities.length">
						<view class="sub-title">关键职责</view>
						<view class="resp" v-for="(r, i) in job.responsibilities" :key="i">
							<text class="resp-no">{{ i + 1 }}</text><text class="flex1">{{ r }}</text>
						</view>
					</view>
				</view>

				<!-- 岗位原文：上面已经有整理过的介绍时默认收起，点一下展开；原文很长时先露出一部分 -->
				<view class="card" v-if="!hasDetail || showRaw">
					<view class="section-title"><text class="sec-bar"></text>岗位职责</view>
					<view class="pre-wrap body-text" :class="{ 'clamp-6': folded }">{{ job.description || '暂无描述' }}</view>
					<view class="divider"></view>
					<view class="section-title"><text class="sec-bar"></text>任职要求</view>
					<view class="pre-wrap body-text" :class="{ 'clamp-6': folded }">{{ job.requirements || '暂无要求' }}</view>
					<view class="raw-toggle" v-if="isLong" @click="descOpen = !descOpen">{{ descOpen ? '收起 ▴' : '… 查看全部' }}</view>
				</view>
				<view class="raw-toggle" v-if="hasDetail" @click="showRaw = !showRaw">{{ showRaw ? '收起岗位描述原文 ▴' : '查看岗位描述原文 ▾' }}</view>

				<view class="card">
					<view class="section-title"><text class="sec-bar"></text>企业信息</view>
					<view class="company-row">
						<view class="avatar avatar-lg" :class="avatarTint(job.companyName)">{{ avatarText(job.companyName) }}</view>
						<view class="flex1">
							<view class="company-name">{{ job.companyName }}</view>
							<view class="row wrap company-tags">
								<text class="tag tag-purple" v-if="job.companyNature">{{ job.companyNature }}</text>
								<text class="tag tag-gray" v-if="job.companyIndustry">{{ job.companyIndustry }}</text>
								<text class="tag tag-gray" v-if="job.companyScale">{{ job.companyScale }}</text>
								<text class="tag tag-gray" v-if="job.companyCity">{{ job.companyCity }}</text>
							</view>
						</view>
					</view>
					<view class="company-line" v-if="job.companyAddress">
						<text class="flex1">📍 {{ job.companyAddress }}</text>
						<text class="copy-act" @click="copyText(job.companyAddress)">复制</text>
					</view>
					<view class="pre-wrap company-desc" v-if="job.companyDescription">{{ job.companyDescription }}</view>
					<!-- 这个岗位的招聘 HR -->
					<view class="hr-card" v-if="job.hrName">
						<view class="avatar" :class="avatarTint(job.hrName)">{{ avatarText(job.hrName) }}</view>
						<view class="flex1">
							<view class="hr-name">{{ job.hrName }}</view>
							<view class="hr-desc">招聘 HR · 发布了这个岗位</view>
						</view>
					</view>
				</view>

				<!-- 相似岗位：同类别、技能重合的其它岗位 -->
				<view class="card" v-if="similar.length">
					<view class="card-head">
						<view class="section-title"><text class="sec-bar"></text>为你推荐</view>
						<text class="tiny muted">同类别、技能相近的岗位</text>
					</view>
					<view class="sim-row" v-for="s in similar" :key="s.id" @click="openJob(s.id)">
						<view class="flex1">
							<view class="sim-title">{{ s.title }}</view>
							<view class="sim-meta">{{ s.companyName }}<text v-if="s.city"> · {{ s.city }}</text><text v-if="s.applicationCount != null"> · {{ s.applicationCount }} 人投递</text></view>
						</view>
						<text class="sim-salary">{{ salary(s.salaryMin, s.salaryMax) }}</text>
					</view>
				</view>
			</view>

			<!-- 右列：智能匹配 / 小贴士 -->
			<view class="detail-side">
				<view class="card card-tint match-card" v-if="matchResult">
					<view class="section-title"><text class="sec-bar"></text>{{ aiModelTitle(matchSource, '智能匹配', matchResult.aiMeta) }}</view>
					<view class="match-score-row">
						<view class="ring" :style="'background: conic-gradient(' + ringColor + ' ' + ring.score + '%, #e9edf5 0)'">
							<view class="ring-inner">
								<view class="ring-num num">{{ ring.score }}</view>
								<view class="ring-unit">匹配分</view>
							</view>
						</view>
						<view class="match-summary flex1">{{ matchResult.summary }}</view>
					</view>
					<!-- 分数下面给一句直白的结论：推荐投递 / 可以一试 / 暂不推荐 -->
					<view class="advice" :class="'advice-' + advice.level" v-if="advice">
						<text class="advice-label">{{ advice.label }}</text>
						<text class="flex1">{{ advice.text }}</text>
					</view>
					<view class="notice notice-gray" style="margin-bottom: 10px" v-if="aiNote(matchResult.aiMeta)">
						<text class="notice-ico">ℹ️</text>{{ aiNote(matchResult.aiMeta) }}
					</view>
					<view class="hg">
						<view class="hg-item good" v-for="h in (matchResult.highlights || [])" :key="h">
							<text class="hg-mark">✓</text><text class="flex1">{{ h }}</text>
						</view>
						<view class="hg-item bad" v-for="g in (matchResult.gaps || [])" :key="g">
							<text class="hg-mark">!</text><text class="flex1">{{ g }}</text>
						</view>
					</view>
				</view>

				<view class="card match-empty" v-else>
					<view class="section-title"><text class="sec-bar"></text>智能匹配</view>
					<view class="muted" style="line-height: 1.7">用你的简历和这个岗位逐项对照，给出匹配分、优势和差距</view>
					<button class="btn btn-small btn-plain" style="margin-top: 12px" :loading="matching" @click="doMatch">开始匹配</button>
				</view>

				<view class="card tips-card">
					<view class="section-title"><text class="sec-bar"></text>投递小贴士</view>
					<view class="tips-item"><text class="tips-ico">✨</text><text class="flex1">点「智能匹配」查看简历与岗位的匹配分析</text></view>
					<view class="tips-item"><text class="tips-ico">📄</text><text class="flex1">支持上传 PDF / Word / TXT 简历，自动解析技能与经历</text></view>
					<view class="tips-item"><text class="tips-ico">🔔</text><text class="flex1">投递后可在「我的投递」跟踪进度</text></view>
				</view>
			</view>
		</view>

		<!-- 投递弹窗：选一份简历，写一句附言 -->
		<view class="mask" v-if="showApply" @click="showApply = false" @touchmove.stop.prevent>
			<view class="dialog" @click.stop>
				<view class="dlg-head">
					<text class="dlg-title">投递「{{ job.title }}」</text>
					<text class="dlg-close" @click="showApply = false">✕</text>
				</view>
				<view class="empty" v-if="!resumes.length" style="padding: 10px 0 16px">
					<view class="empty-ico">📄</view>
					<view class="empty-title">你还没有上传简历</view>
					<view class="empty-desc">上传一份简历后才能投递</view>
					<button class="btn btn-small btn-plain" @click="goResume">去上传简历</button>
				</view>
				<template v-else>
					<view class="label">选择简历</view>
					<view class="option" v-for="r in resumes" :key="r.id" :class="{ active: resumeId === r.id }" @click="resumeId = r.id">
						<text class="option-check">{{ resumeId === r.id ? '●' : '○' }}</text>
						<text class="flex1">{{ r.fileName }}</text>
						<text v-if="r.isDefault === 1" class="tag tag-green" style="margin: 0">默认</text>
					</view>
					<!-- 投递前看一眼匹配：这份简历算过的直接给结论，没算过的可以在这里当场算 -->
					<view class="apply-match" :class="{ 'score-rule': matchSource !== 'MODEL' }">
						<template v-if="matchReady">
							<view class="apply-match-score num">{{ matchText(matchSource, matchResult.score) }}</view>
							<view class="advice advice-inline" :class="'advice-' + advice.level" v-if="advice">
								<text class="advice-label">{{ advice.label }}</text>
								<text class="flex1">{{ advice.text }}</text>
							</view>
							<view class="apply-match-line" v-if="(matchResult.gaps || []).length">与岗位的差距：{{ (matchResult.gaps || []).join('、') }}</view>
							<view class="apply-match-line" v-else>没有发现明显的技能差距</view>
						</template>
						<view class="row between center apply-match-head" v-else>
							<text class="flex1 apply-match-line">投递前先对照这份简历和岗位，看看差距在哪</text>
							<button class="btn btn-small btn-plain apply-match-btn" :loading="matching" @click="doMatch">开始匹配</button>
						</view>
					</view>
					<view class="label">求职附言（选填）</view>
					<textarea class="textarea" v-model="coverLetter" placeholder="一两句话说明你为什么适合这个岗位" :maxlength="200" />
					<view class="dlg-foot">
						<button class="btn flex1" :loading="applying" @click="submitApply">确认投递</button>
						<button class="btn btn-gray flex1" @click="showApply = false">再想想</button>
					</view>
				</template>
			</view>
		</view>

		<!-- 吸底操作栏 -->
		<view class="action-bar">
			<view class="action-bar-inner">
				<view class="bar-info">
					<view class="bar-title">{{ job.title }}</view>
					<view class="bar-salary">{{ salary(job.salaryMin, job.salaryMax) }}</view>
				</view>
				<button class="btn btn-plain bar-btn" :loading="matching" @click="doMatch">智能匹配</button>
				<button class="btn bar-btn" :disabled="job.applied" @click="openApply">{{ job.applied ? '已投递' : '立即投递' }}</button>
			</view>
		</view>
		<!-- 智能助手：右下角悬浮入口 -->
		<assistant />
	</view>
</template>

<script>
	import { get, getSilent, post, AI_TIMEOUT } from '../../utils/request.js'
	import { requireLogin } from '../../utils/auth.js'
	import { salaryText, skillList, fmtDate, aiModelTitle, aiNote, detailLabel, detailNote, matchScoreText, matchAdvice } from '../../utils/format.js'
	import { avatarText, avatarTint, copyText, countUp, stopCountUp } from '../../utils/ui.js'

	export default {
		data() {
			return {
				id: null,
				job: null,
				// 同类别、技能相近的岗位
				similar: [],
				// 有了整理过的岗位介绍时，岗位原文默认收起
				showRaw: false,
				// 岗位原文很长时先折叠，点“查看全部”展开
				descOpen: false,
				resumes: [],
				resumeId: null,
				showApply: false,
				coverLetter: '',
				matchResult: null,
				// 这份匹配结果是用哪份简历算的；换了简历就要重新算
				matchResumeId: null,
				matching: false,
				applying: false,
				// 环上的数字从 0 滚到匹配分
				ring: {
					score: 0
				}
			}
		},
		computed: {
			ringColor() {
				const score = this.matchResult ? this.matchResult.score : 0
				if (score >= 85) return '#10b981'
				if (score >= 70) return '#f59e0b'
				return '#ef4444'
			},
			// 匹配结果的来源：MODEL / RULE；没点过匹配时为空
			matchSource() {
				return this.matchResult && this.matchResult.aiMeta ? this.matchResult.aiMeta.source : ''
			},
			// 岗位介绍的四块里只要有一样，就显示“岗位介绍”卡片
			hasDetail() {
				const j = this.job
				return !!j && !!(j.lookingFor || (j.highlights && j.highlights.length)
					|| (j.keywords && j.keywords.length) || (j.responsibilities && j.responsibilities.length))
			},
			// 原文估计超过六行时才折叠：按换行分段，每段按一行的字数折算
			isLong() {
				const j = this.job || {}
				const lines = (text) => String(text || '').split('\n').reduce((sum, para) => sum + Math.max(1, Math.ceil(para.length / 24)), 0)
				return lines(j.description) > 6 || lines(j.requirements) > 6
			},
			// 现在是否处于折叠状态：原文长、并且还没点“查看全部”
			folded() {
				return this.isLong && !this.descOpen
			},
			// 匹配分下面的一句结论：推荐投递 / 可以一试 / 暂不推荐
			advice() {
				return this.matchResult ? matchAdvice(this.matchResult.score) : null
			},
			// 匹配结果是不是当前选中的这份简历的
			matchReady() {
				return !!this.matchResult && this.matchResumeId === this.resumeId
			}
		},
		onLoad(options) {
			this.id = options.id
		},
		onShow() {
			if (!requireLogin('SEEKER')) return
			this.loadJob()
			this.loadResumes()
		},
		onUnload() {
			stopCountUp(this)
		},
		methods: {
			salary: salaryText,
			skills: skillList,
			date: fmtDate,
			aiModelTitle,
			aiNote,
			detailLabel,
			detailNote,
			avatarText,
			avatarTint,
			copyText,
			matchText: matchScoreText,
			loadJob() {
				get('/biz/jobs/detail/' + this.id).then(job => {
					this.job = job
				}).catch(() => {})
				getSilent('/biz/jobs/' + this.id + '/similar').then(list => {
					this.similar = list || []
				}).catch(() => {})
			},
			// 相似岗位直接换掉当前页，返回时回到上一个来源（列表或上一份岗位）
			openJob(id) {
				if (id === Number(this.id)) return
				uni.redirectTo({ url: '/pages/seeker/job-detail?id=' + id })
			},
			loadResumes() {
				get('/biz/resumes/my').then(list => {
					this.resumes = list || []
					const def = this.resumes.find(r => r.isDefault === 1) || this.resumes[0]
					if (def && !this.resumeId) this.resumeId = def.id
				}).catch(() => {})
			},
			goResume() {
				uni.navigateTo({ url: '/pages/seeker/resume' })
			},
			doMatch() {
				if (!this.resumes.length) {
					uni.showToast({ title: '请先上传简历', icon: 'none' })
					return
				}
				if (this.matching) return
				const rid = this.resumeId || (this.resumes.find(r => r.isDefault === 1) || this.resumes[0]).id
				this.resumeId = rid
				this.matching = true
				get(`/biz/jobs/${this.id}/match`, { resumeId: rid }, { timeout: AI_TIMEOUT }).then(res => {
					this.matching = false
					this.ring.score = 0
					this.matchResult = res
					this.matchResumeId = rid
					countUp(this, 'ring', { score: res.score || 0 }, 900)
				}).catch(() => {
					this.matching = false
				})
			},
			openApply() {
				if (this.job.applied) return
				if (!this.resumes.length) {
					this.showApply = true
					return
				}
				this.showApply = true
			},
			submitApply() {
				if (!this.resumeId) {
					uni.showToast({ title: '请选择简历', icon: 'none' })
					return
				}
				if (this.applying) return
				this.applying = true
				post('/biz/applications/apply', {
					jobId: Number(this.id),
					resumeId: this.resumeId,
					coverLetter: this.coverLetter
				}).then(() => {
					this.applying = false
					this.showApply = false
					this.job.applied = true
					// 匹配分由 agent-service 异步算好后回写，投递接口不再等它
					uni.showToast({
						title: '投递成功，匹配分稍后更新',
						icon: 'none'
					})
				}).catch(() => {
					this.applying = false
				})
			}
		}
	}
</script>

<style>
	.detail-page {
		padding-bottom: 120px;
	}

	.detail-layout {
		display: flex;
		flex-direction: column;
	}

	.detail-main {
		min-width: 0;
	}

	@media (min-width: 980px) {
		.detail-layout {
			flex-direction: row;
			align-items: flex-start;
			gap: 18px;
		}

		.detail-main {
			flex: 1;
		}

		.detail-side {
			width: 360px;
			flex-shrink: 0;
			position: sticky;
			top: calc(var(--window-top) + 16px);
		}
	}

	/* 岗位头卡 */
	.job-hero {
		background: linear-gradient(135deg, #ffffff 0%, #f6f7ff 60%, #eef1ff 100%);
		border: 1px solid #e3e8ff;
	}

	.hero-head {
		display: flex;
		justify-content: space-between;
		align-items: flex-start;
		gap: 10px;
	}

	.detail-title {
		font-size: 22px;
		font-weight: 800;
		color: var(--ink);
		line-height: 1.35;
	}

	.detail-salary {
		color: var(--orange);
		font-weight: 800;
		font-size: 20px;
		margin-top: 4px;
	}

	.salary-unit {
		font-size: 12px;
		font-weight: 500;
		color: #fb923c;
	}

	.applied-badge {
		background: #ecfdf5;
		color: #059669;
		font-size: 12px;
		font-weight: 600;
		padding: 4px 12px;
		border-radius: 999px;
		border: 1px solid #a7f3d0;
		white-space: nowrap;
		flex-shrink: 0;
	}

	.detail-meta {
		display: flex;
		flex-wrap: wrap;
		gap: 8px;
		margin-top: 14px;
	}

	.meta-pill {
		background: #fff;
		border: 1px solid #e5e9f5;
		color: var(--ink-2);
		font-size: 12px;
		padding: 3px 10px;
		border-radius: 8px;
	}

	.skills {
		margin-top: 12px;
	}

	.detail-foot {
		display: flex;
		gap: 16px;
		font-size: 12px;
		color: var(--muted);
		margin-top: 8px;
	}

	/* 岗位介绍 */
	.detail-note {
		font-size: 12px;
		color: var(--muted);
		margin: -4px 0 4px;
	}

	.detail-block {
		margin-top: 14px;
	}

	.sub-title {
		font-size: 14px;
		font-weight: 700;
		color: var(--ink);
		margin-bottom: 6px;
	}

	.highlight {
		display: flex;
		align-items: flex-start;
		gap: 8px;
		font-size: 13.5px;
		color: var(--ink-2);
		line-height: 1.7;
		padding: 2px 0;
	}

	.highlight-mark {
		color: var(--brand);
		flex-shrink: 0;
	}

	.tag-keyword {
		font-weight: 600;
	}

	.resp {
		display: flex;
		align-items: flex-start;
		gap: 8px;
		font-size: 13.5px;
		color: var(--ink-2);
		line-height: 1.7;
		padding: 2px 0;
	}

	.resp-no {
		flex-shrink: 0;
		width: 20px;
		height: 20px;
		border-radius: 50%;
		background: var(--brand-soft);
		color: var(--brand);
		font-size: 11px;
		font-weight: 700;
		display: flex;
		align-items: center;
		justify-content: center;
		margin-top: 3px;
	}

	.raw-toggle {
		text-align: center;
		font-size: 12.5px;
		font-weight: 600;
		color: var(--ink-3);
		padding: 10px 0 2px;
		cursor: pointer;
	}

	.raw-toggle:active {
		opacity: 0.6;
	}

	/* 投递弹窗里的匹配提示 */
	.apply-match {
		background: var(--brand-soft);
		border: 1px solid var(--brand-line);
		border-radius: 12px;
		padding: 10px 12px;
		margin: 2px 0 14px;
	}

	.apply-match-head {
		gap: 10px;
	}

	.apply-match-score {
		font-size: 15px;
		font-weight: 700;
		color: var(--brand);
	}

	/* 规则算的分数不强调 */
	.apply-match.score-rule {
		background: var(--fill);
		border-color: var(--line);
	}

	.apply-match.score-rule .apply-match-score {
		color: var(--ink-2);
	}

	.apply-match-line {
		font-size: 12.5px;
		color: var(--ink-2);
		line-height: 1.6;
	}

	.apply-match-score + .apply-match-line {
		margin-top: 3px;
	}

	.apply-match-btn {
		margin: 0 0 0 10px;
		flex-shrink: 0;
	}

	.body-text {
		font-size: 13.5px;
		color: var(--ink-2);
		line-height: 1.8;
	}

	/* 企业信息 */
	.company-row {
		display: flex;
		align-items: center;
		gap: 12px;
	}

	.company-name {
		font-size: 15px;
		font-weight: 700;
	}

	.company-tags {
		margin-top: 2px;
	}

	.company-tags .tag {
		margin-bottom: 0;
	}

	.company-line {
		display: flex;
		align-items: center;
		font-size: 12.5px;
		color: var(--ink-3);
		margin-top: 12px;
		background: var(--fill);
		border-radius: 10px;
		padding: 8px 12px;
		line-height: 1.6;
	}

	.company-desc {
		font-size: 12.5px;
		color: var(--ink-3);
		line-height: 1.8;
		margin-top: 10px;
	}

	/* 智能匹配 */
	.match-score-row {
		display: flex;
		align-items: center;
		gap: 14px;
		margin-bottom: 12px;
	}

	.match-summary {
		font-size: 13px;
		color: var(--ink-2);
		line-height: 1.7;
	}

	.hg-item {
		display: flex;
		align-items: flex-start;
		gap: 8px;
		font-size: 13px;
		line-height: 1.65;
		padding: 5px 0;
	}

	.hg-mark {
		flex-shrink: 0;
		width: 18px;
		height: 18px;
		border-radius: 50%;
		font-size: 11px;
		font-weight: 800;
		display: flex;
		align-items: center;
		justify-content: center;
		margin-top: 2px;
	}

	.hg-item.good {
		color: #047857;
	}

	.hg-item.good .hg-mark {
		background: var(--green-soft);
		color: #059669;
	}

	.hg-item.bad {
		color: #b45309;
	}

	.hg-item.bad .hg-mark {
		background: var(--amber-soft);
		color: #d97706;
	}

	.match-empty {
		text-align: center;
	}

	.match-empty .section-title {
		justify-content: center;
	}

	/* 是否推荐投递：匹配分下面的一句结论 */
	.advice {
		display: flex;
		align-items: center;
		gap: 8px;
		padding: 8px 10px;
		border-radius: 10px;
		font-size: 12.5px;
		line-height: 1.6;
		margin-bottom: 10px;
	}

	.advice-inline {
		margin: 4px 0 8px;
	}

	.advice-label {
		flex-shrink: 0;
		font-size: 12px;
		font-weight: 700;
		padding: 2px 10px;
		border-radius: 999px;
		white-space: nowrap;
	}

	.advice-yes {
		background: var(--green-soft);
		color: #047857;
	}

	.advice-yes .advice-label {
		background: #059669;
		color: #fff;
	}

	.advice-maybe {
		background: var(--amber-soft);
		color: #b45309;
	}

	.advice-maybe .advice-label {
		background: #d97706;
		color: #fff;
	}

	.advice-no {
		background: var(--red-soft);
		color: #b91c1c;
	}

	.advice-no .advice-label {
		background: #dc2626;
		color: #fff;
	}

	/* 招聘 HR */
	.hr-card {
		display: flex;
		align-items: center;
		gap: 10px;
		margin-top: 14px;
		padding: 10px 12px;
		background: var(--fill);
		border: 1px solid var(--line);
		border-radius: 12px;
	}

	.hr-name {
		font-size: 14px;
		font-weight: 700;
		color: var(--ink);
	}

	.hr-desc {
		font-size: 12px;
		color: var(--muted);
		margin-top: 1px;
	}

	/* 相似岗位 */
	.sim-row {
		display: flex;
		align-items: center;
		gap: 10px;
		padding: 11px 0;
		border-top: 1px solid var(--line);
		cursor: pointer;
	}

	.sim-row:active {
		opacity: 0.7;
	}

	.sim-title {
		font-size: 14px;
		font-weight: 700;
		color: var(--ink);
		white-space: nowrap;
		overflow: hidden;
		text-overflow: ellipsis;
	}

	.sim-meta {
		font-size: 12px;
		color: var(--muted);
		margin-top: 2px;
		white-space: nowrap;
		overflow: hidden;
		text-overflow: ellipsis;
	}

	.sim-salary {
		flex-shrink: 0;
		font-size: 13px;
		color: var(--orange);
		font-weight: 800;
	}

	/* 小贴士 */
	.tips-card {
		background: linear-gradient(160deg, #fafbff, #f3f5ff);
		border: 1px dashed #d6dcfb;
	}

	.tips-item {
		display: flex;
		align-items: flex-start;
		gap: 8px;
		font-size: 12.5px;
		color: var(--ink-3);
		padding: 5px 0;
		line-height: 1.65;
	}

	.tips-ico {
		flex-shrink: 0;
	}

	/* 吸底栏 */
	.bar-info {
		flex: 1;
		min-width: 0;
	}

	.bar-title {
		font-size: 13.5px;
		font-weight: 600;
		overflow: hidden;
		white-space: nowrap;
		text-overflow: ellipsis;
	}

	.bar-salary {
		font-size: 13px;
		color: var(--orange);
		font-weight: 800;
	}

	/* 吸底栏里的两个按钮宽度固定，剩下的地方留给岗位名和薪资 */
	.bar-btn {
		flex: 0 0 auto;
		width: auto;
		min-width: 104px;
		margin: 0;
	}
</style>
