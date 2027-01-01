<template>
	<view class="page page-narrow">
		<!-- 上传：整块卡片就是上传按钮 -->
		<view class="upload-card" @click="chooseFile">
			<view class="upload-ico">{{ uploading ? '⏫' : '📄' }}</view>
			<view class="flex1">
				<view class="upload-title">{{ uploading ? '正在上传并解析…' : '上传一份新简历' }}</view>
				<view class="upload-desc">PDF / DOCX / TXT，上传后自动解析技能与经历</view>
			</view>
			<button class="btn btn-small" :loading="uploading" @click.stop="chooseFile">选择文件</button>
		</view>

		<!-- 解析说明 -->
		<view class="notice">
			<text class="notice-ico">💡</text>
			<view class="flex1">解析会把简历整理成结构化档案（学历、院校、技能），之后的匹配、推荐和面试出题都用它。<text class="link" @click="goTips = !goTips">{{ goTips ? '收起' : '怎么让解析更准？' }}</text>
				<view class="pre-wrap tips" v-if="goTips">1. 用文字版的 PDF，不要用扫描件或图片
2. 技能单独成行，用逗号分隔
3. 教育、工作经历分段写清楚时间</view>
			</view>
		</view>

		<view class="job-grid" v-if="loading && !resumes.length">
			<view class="card skeleton-card" v-for="i in 2" :key="i">
				<view class="skeleton" style="width: 45%; height: 18px; margin-bottom: 16px"></view>
				<view class="skeleton" style="width: 96%; height: 60px"></view>
			</view>
		</view>

		<view class="empty card" v-if="!resumes.length && !loading">
			<view class="empty-ico">📄</view>
			<view class="empty-title">还没有简历</view>
			<view class="empty-desc">点上面的卡片上传一份，系统会自动解析</view>
		</view>

		<view class="card resume-card stagger-item" v-for="r in resumes" :key="r.id">
			<view class="resume-head">
				<view class="file-ico">{{ fileIco(r.fileType) }}</view>
				<view class="flex1">
					<view class="row">
						<text class="file-name">{{ r.fileName }}</text>
						<text v-if="r.isDefault === 1" class="tag tag-green" style="margin: 0 0 0 8px">默认</text>
					</view>
					<view class="muted">{{ fileText(r.fileType) }} · 上传于 {{ fmt(r.createdAt) }}</view>
				</view>
			</view>

			<!-- 解析状态：已解析 / 待解析 / 失败，以及是谁解析的 -->
			<view class="row wrap status-row">
				<text class="tag tag-dot" :class="r.status === 'PARSED' ? 'tag-green' : (r.status === 'FAILED' ? 'tag-red' : 'tag-orange')">{{ r.status === 'PARSED' ? '已解析' : (r.status === 'FAILED' ? '解析失败' : '待解析') }}</text>
				<!-- 解析来自大模型还是本地规则；旧数据没有标记就不显示 -->
				<text v-if="r.status === 'PARSED' && aiLabel(r.parseSource)" class="tag"
					:class="r.parseSource === 'MODEL' ? 'tag-green' : 'tag-gray'">{{ aiLabel(r.parseSource) }}</text>
			</view>

			<!-- 解析结果 -->
			<view v-if="parsed(r)" class="parsed-box">
				<view class="parsed-title">解析结果</view>
				<view class="rule-note" v-if="r.parseSource === 'RULE'">由本地规则解析，未使用大模型</view>
				<view class="row wrap">
					<text v-if="parsed(r).name" class="tag tag-purple">👤 {{ parsed(r).name }}</text>
					<text v-if="parsed(r).education" class="tag">🎓 {{ parsed(r).education }}</text>
					<text v-if="parsed(r).school" class="tag">🏫 {{ parsed(r).school }}</text>
					<text v-if="parsed(r).major" class="tag">📚 {{ parsed(r).major }}</text>
					<text v-if="parsed(r).workYears" class="tag">⏳ {{ parsed(r).workYears }}年经验</text>
					<text v-if="parsed(r).phone" class="tag">📱 {{ parsed(r).phone }}</text>
				</view>
				<view class="row wrap" v-if="parsed(r).skills && parsed(r).skills.length">
					<text class="tag tag-green" v-for="s in parsed(r).skills" :key="s">{{ s }}</text>
				</view>
				<view class="parsed-summary" v-if="parsed(r).summary">{{ parsed(r).summary }}</view>
			</view>

			<view class="resume-acts">
				<button class="btn btn-small btn-plain" @click="showFull(r)">查看全文</button>
				<button v-if="r.isDefault !== 1" class="btn btn-small btn-plain" @click="setDefault(r.id)">设为默认</button>
				<button class="btn btn-small btn-ghost" @click="reparse(r.id)">重新解析</button>
				<button class="btn btn-small btn-ghost btn-del" @click="remove(r.id)">删除</button>
			</view>
		</view>

		<view class="list-end" v-if="resumes.length">— 共 {{ resumes.length }} 份简历 —</view>

		<!-- 简历全文：上传时的原文，原样显示 -->
		<view class="mask" v-if="full" @click="full = null" @touchmove.stop.prevent>
			<view class="dialog full-dialog" @click.stop>
				<view class="dlg-head">
					<text class="dlg-title">简历全文</text>
					<text class="dlg-close" @click="full = null">✕</text>
				</view>
				<view class="full-file">
					<text class="file-ico">{{ fileIco(full.fileType) }}</text>
					<view class="flex1">
						<view class="file-name">{{ full.fileName }}</view>
						<view class="muted">{{ full.rawText.length }} 字 · 上传于 {{ fmt(full.createdAt) }}</view>
					</view>
				</view>
				<scroll-view class="full-body" scroll-y>
					<text class="pre-wrap">{{ full.rawText }}</text>
				</scroll-view>
				<view class="dlg-foot">
					<button class="btn btn-plain" @click="copyFull">复制全文</button>
					<button class="btn" @click="full = null">关闭</button>
				</view>
			</view>
		</view>
		<!-- 智能助手：右下角悬浮入口 -->
		<assistant />
	</view>
</template>

<script>
	import { get, put, post, del, uploadResume, AI_TIMEOUT } from '../../utils/request.js'
	import { requireLogin } from '../../utils/auth.js'
	import { safeParse, fmtTime, aiLabel } from '../../utils/format.js'
	import { copyText } from '../../utils/ui.js'

	export default {
		data() {
			return {
				resumes: [],
				uploading: false,
				loading: false,
				goTips: false,
				// 弹窗里正在看全文的那份简历
				full: null
			}
		},
		onShow() {
			if (!requireLogin('SEEKER')) return
			this.load()
		},
		onPullDownRefresh() {
			const done = () => uni.stopPullDownRefresh()
			this.load().then(done, done)
		},
		methods: {
			fmt: fmtTime,
			aiLabel: aiLabel,
			fileIco(type) {
				if (type === 'pdf') return '📕'
				if (type === 'docx') return '📘'
				return '📄'
			},
			fileText(type) {
				return String(type || 'file').toUpperCase()
			},
			parsed(r) {
				return safeParse(r.parsedJson)
			},
			load() {
				this.loading = true
				return get('/biz/resumes/my').then(list => {
					this.loading = false
					this.resumes = list || []
				}).catch(() => {
					this.loading = false
				})
			},
			chooseFile() {
				// #ifdef H5
				uni.chooseFile({
					count: 1,
					extension: ['.pdf', '.docx', '.txt'],
					success: (res) => {
						if (res.tempFilePaths && res.tempFilePaths.length) {
							this.doUpload(res.tempFilePaths[0])
						}
					}
				})
				// #endif
				// #ifndef H5
				uni.chooseMessageFile({
					count: 1,
					type: 'file',
					extension: ['pdf', 'docx', 'txt'],
					success: (res) => {
						if (res.tempFiles && res.tempFiles.length) {
							this.doUpload(res.tempFiles[0].path)
						}
					}
				})
				// #endif
			},
			doUpload(path) {
				this.uploading = true
				uploadResume(path).then(resume => {
					this.uploading = false
					uni.showToast({
						title: resume.status === 'PARSED' ? '上传并解析成功' : '已上传，解析未完成',
						icon: 'none'
					})
					this.fillProfile(resume)
					this.load()
				}).catch(() => {
					this.uploading = false
				})
			},
			// 简历解析出结果后，用它在“求职者档案”里补上还空着的项（姓名、学历、院校、技能……）；已经填过的不动
			fillProfile(resume) {
				const parsed = this.parsed(resume)
				if (resume.status !== 'PARSED' || !parsed) return
				post('/user/profile/seeker/fill', parsed).then(r => {
					const filled = (r && r.filled) || []
					if (filled.length) {
						uni.showToast({ title: '已补全求职者档案：' + filled.join('、'), icon: 'none', duration: 2500 })
					}
				}).catch(() => {})
			},
			// 简历全文：列表接口已经带了原文，没有时（旧数据）再单独取一次
			showFull(r) {
				if (r.rawText) {
					this.full = r
					return
				}
				get(`/biz/resumes/detail/${r.id}`).then(detail => {
					this.full = detail
				}).catch(() => {})
			},
			copyFull() {
				if (!this.full || !this.full.rawText) return
				copyText(this.full.rawText)
			},
			setDefault(id) {
				put(`/biz/resumes/${id}/default`).then(() => {
					uni.showToast({ title: '已设为默认简历', icon: 'none' })
					this.load()
				}).catch(() => {})
			},
			reparse(id) {
				post(`/biz/resumes/${id}/reparse`, undefined, { timeout: AI_TIMEOUT }).then(resume => {
					uni.showToast({ title: resume.status === 'PARSED' ? '解析完成' : '解析失败', icon: 'none' })
					this.fillProfile(resume)
					this.load()
				}).catch(() => {})
			},
			remove(id) {
				uni.showModal({
					title: '提示',
					content: '确定删除该简历吗？',
					success: (r) => {
						if (r.confirm) {
							del(`/biz/resumes/${id}`).then(() => {
								uni.showToast({ title: '已删除', icon: 'none' })
								this.load()
							}).catch(() => {})
						}
					}
				})
			}
		}
	}
</script>

<style>
	.upload-card {
		display: flex;
		align-items: center;
		gap: 14px;
		background: linear-gradient(135deg, #eef2ff, #f5f3ff);
		border: 1px dashed #c7d2fe;
		border-radius: 18px;
		padding: 18px 20px;
		margin-bottom: 14px;
		cursor: pointer;
		transition: all 0.2s var(--ease);
	}

	.upload-card:active {
		transform: scale(0.99);
	}

	.upload-ico {
		width: 50px;
		height: 50px;
		border-radius: 15px;
		background: #fff;
		display: flex;
		align-items: center;
		justify-content: center;
		font-size: 24px;
		box-shadow: var(--shadow-sm);
		flex-shrink: 0;
	}

	.upload-title {
		font-size: 16px;
		font-weight: 700;
		color: var(--ink);
	}

	.upload-desc {
		font-size: 12px;
		color: var(--ink-3);
		margin-top: 2px;
	}

	.tips {
		margin-top: 8px;
		padding-top: 8px;
		border-top: 1px dashed #dbe3ff;
		color: var(--ink-3);
		font-size: 12px;
		line-height: 1.8;
	}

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

	.skeleton-card {
		height: 150px;
	}

	.resume-card {
		animation: slideUp 0.3s var(--ease) backwards;
	}

	.resume-head {
		display: flex;
		align-items: center;
		gap: 12px;
	}

	.file-ico {
		width: 44px;
		height: 44px;
		border-radius: 13px;
		background: var(--fill);
		display: flex;
		align-items: center;
		justify-content: center;
		font-size: 22px;
		flex-shrink: 0;
	}

	.file-name {
		font-size: 14.5px;
		font-weight: 700;
		word-break: break-all;
	}

	.status-row {
		margin-top: 12px;
	}

	.status-row .tag {
		margin-bottom: 0;
	}

	.parsed-box {
		background: var(--fill);
		border: 1px solid #eef0fb;
		border-radius: 12px;
		padding: 12px 14px;
		margin-top: 12px;
	}

	.parsed-title {
		font-size: 12px;
		font-weight: 700;
		color: var(--ink-3);
		letter-spacing: 1px;
		margin-bottom: 8px;
	}

	.rule-note {
		font-size: 12px;
		color: var(--ink-3);
		background: #fff;
		border-radius: 8px;
		padding: 5px 10px;
		margin-bottom: 8px;
	}

	.parsed-summary {
		font-size: 12.5px;
		color: var(--ink-3);
		margin-top: 4px;
		line-height: 1.7;
	}

	.resume-acts {
		display: flex;
		flex-wrap: wrap;
		gap: 8px;
		margin-top: 12px;
	}

	.btn-del {
		color: var(--red);
	}

	/* 简历全文弹窗：正文区域自己滚动，长简历也不会把按钮顶出屏幕 */
	.full-dialog {
		display: flex;
		flex-direction: column;
		max-height: 86vh;
		overflow: hidden;
	}

	.full-file {
		display: flex;
		align-items: center;
		gap: 12px;
		margin-bottom: 12px;
	}

	.full-body {
		height: 50vh;
		max-height: 460px;
		padding: 14px 16px;
		box-sizing: border-box;
		background: var(--fill);
		border: 1px solid var(--line);
		border-radius: 12px;
		font-size: 13.5px;
		line-height: 1.9;
		color: var(--ink-2);
	}

	.full-dialog .dlg-foot .btn {
		flex: 1;
	}
</style>
