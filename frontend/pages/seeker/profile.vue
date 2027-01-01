<template>
	<view class="page page-narrow">
		<!-- 个人信息卡：只读。手机、邮箱旁边各有一个复制小按钮；改资料走右上角的“编辑资料” -->
		<view class="profile-hero">
			<view class="row">
				<view class="p-avatar">{{ avatarText(user.nickname || user.username) }}</view>
				<view class="flex1">
					<view class="p-name">{{ profile.realName || user.nickname || user.username }}</view>
					<view class="p-meta"><text class="p-role">{{ roleText }}</text>账号 {{ user.username }}</view>
				</view>
				<view class="p-edit" @click="openEdit">✎ 编辑资料</view>
			</view>
			<view class="p-contacts">
				<view class="p-contact">
					<text class="pc-ico">📱</text>
					<text class="pc-text">{{ user.phone || '未填写手机' }}</text>
					<text v-if="user.phone" class="pc-copy" @click="copyText(user.phone)">复制</text>
				</view>
				<view class="p-contact">
					<text class="pc-ico">✉️</text>
					<text class="pc-text">{{ user.email || '未填写邮箱' }}</text>
					<text v-if="user.email" class="pc-copy" @click="copyText(user.email)">复制</text>
				</view>
			</view>
		</view>

		<!-- 四个快捷入口横向排开，各是一张卡片 -->
		<view class="quick-grid">
			<view class="quick-card" v-for="m in menus" :key="m.key" @click="go(m.url)">
				<view class="menu-icon" :class="m.tint">{{ m.icon }}</view>
				<view class="quick-body">
					<view class="quick-title">{{ m.title }}</view>
					<view class="quick-desc">{{ menuDesc(m) }}</view>
				</view>
				<text class="quick-arrow">›</text>
			</view>
		</view>

		<!-- 求职者档案：只读展示，要改点“编辑资料” -->
		<view class="card">
			<view class="card-head">
				<view class="section-title"><text class="sec-bar"></text>求职者档案</view>
				<text class="sec-more" @click="openEdit">编辑资料 ›</text>
			</view>
			<view class="notice" v-if="missing.length && parsedResume">
				<text class="notice-ico">💡</text>
				<view class="flex1">
					档案里还有 {{ missing.length }} 项没填（{{ missing.join('、') }}）。
					<text class="link" @click="fillFromResume">用已上传的简历补全</text>
				</view>
			</view>
			<view class="notice" v-else-if="missing.length > 4">
				<text class="notice-ico">💡</text>
				<view class="flex1">档案越完整，匹配、推荐和面试出题越准。<text class="link" @click="go('/pages/seeker/resume')">上传简历，自动填入档案</text></view>
			</view>
			<view class="info-grid">
				<view class="info-cell" v-for="f in fields" :key="f.key">
					<view class="info-k">{{ f.label }}</view>
					<view class="info-v" :class="{ 'info-empty': !f.value }">{{ f.value || '未填写' }}</view>
				</view>
			</view>
			<view class="info-block">
				<view class="info-k">技能标签</view>
				<view class="row wrap" v-if="skillList(profile.skills).length">
					<text class="tag" v-for="s in skillList(profile.skills)" :key="s">{{ s }}</text>
				</view>
				<view v-else class="info-v info-empty">未填写</view>
			</view>
			<view class="info-block">
				<view class="info-k">自我介绍</view>
				<view class="info-v pre-wrap" :class="{ 'info-empty': !profile.selfIntro }">{{ profile.selfIntro || '还没有写自我介绍' }}</view>
			</view>
		</view>

		<!-- 修改密码 -->
		<view class="card">
			<view class="section-title"><text class="sec-bar"></text>修改密码</view>
			<view class="field">
				<view class="label">原密码</view>
				<view class="input-box">
					<input class="input-box-input" password v-model="pwd.oldPassword" placeholder="请输入原密码" />
				</view>
			</view>
			<view class="field">
				<view class="label">新密码（6-20位）</view>
				<view class="input-box">
					<input class="input-box-input" :password="!showPwd" v-model="pwd.newPassword" placeholder="请输入新密码" />
					<text class="input-box-act" @click="showPwd = !showPwd">{{ showPwd ? '隐藏' : '显示' }}</text>
				</view>
			</view>
			<button class="btn btn-plain" :loading="changingPwd" @click="changePwd">修改密码</button>
			<view class="hint" style="margin-top: 8px">修改成功后需要重新登录</view>
		</view>

		<button class="btn btn-ghost logout" @click="logout">退出登录</button>

		<!-- 编辑资料：档案各项和手机、邮箱都在这里改 -->
		<view class="mask" v-if="editing" @click="editing = false" @touchmove.stop.prevent>
			<view class="dialog" @click.stop>
				<view class="dlg-head">
					<text class="dlg-title">编辑资料</text>
					<text class="dlg-close" @click="editing = false">✕</text>
				</view>
				<view class="label">账号信息</view>
				<view class="form-grid">
					<view class="field">
						<view class="label">手机号</view>
						<input class="input" v-model="form.phone" :maxlength="11" type="number" placeholder="11 位手机号" />
					</view>
					<view class="field">
						<view class="label">邮箱</view>
						<input class="input" v-model="form.email" :maxlength="50" placeholder="name@example.com" />
					</view>
				</view>
				<view class="tiny" style="margin: -6px 0 14px">手机和邮箱留空表示不修改</view>
				<view class="label">求职者档案</view>
				<view class="form-grid">
					<view class="field">
						<view class="label">真实姓名</view>
						<input class="input" v-model="form.realName" placeholder="真实姓名" />
					</view>
					<view class="field">
						<view class="label">性别</view>
						<picker :range="genders" @change="e => form.gender = genders[e.detail.value]">
							<view class="input picker">{{ form.gender || '请选择' }}<text class="picker-caret">▾</text></view>
						</picker>
					</view>
					<view class="field">
						<view class="label">所在城市</view>
						<input class="input" v-model="form.city" placeholder="如：杭州" />
					</view>
					<view class="field">
						<view class="label">学历</view>
						<picker :range="educations" @change="e => form.education = educations[e.detail.value]">
							<view class="input picker">{{ form.education || '请选择' }}<text class="picker-caret">▾</text></view>
						</picker>
					</view>
					<view class="field">
						<view class="label">毕业院校</view>
						<input class="input" v-model="form.school" placeholder="毕业院校" />
					</view>
					<view class="field">
						<view class="label">专业</view>
						<input class="input" v-model="form.major" placeholder="专业" />
					</view>
					<view class="field">
						<view class="label">工作年限（年）</view>
						<input class="input" v-model="form.workYears" type="number" placeholder="如：2" />
					</view>
				</view>
				<view class="label">技能标签（逗号分隔）</view>
				<input class="input" v-model="form.skills" placeholder="如: Java,Spring Boot,MySQL" />
				<!-- 边输入边预览：这些标签会用于岗位匹配和推荐 -->
				<view class="skill-preview" v-if="skillList(form.skills).length">
					<text class="tag" v-for="s in skillList(form.skills)" :key="s">{{ s }}</text>
				</view>
				<view class="hint" style="margin-top: 6px">匹配、推荐和面试出题都会用到这些技能</view>
				<view class="label">自我介绍</view>
				<textarea class="textarea" v-model="form.selfIntro" :maxlength="300" placeholder="用几句话介绍你的经历和优势" />
				<view class="row between" style="margin: -8px 0 4px">
					<text class="tiny">简短的介绍能让 HR 更快了解你</text>
					<text class="tiny">{{ form.selfIntro.length }} / 300</text>
				</view>
				<view class="dlg-foot">
					<button class="btn btn-ghost" @click="editing = false">取消</button>
					<button class="btn" :loading="saving" @click="save">保存</button>
				</view>
			</view>
		</view>
		<!-- 智能助手：右下角悬浮入口 -->
		<assistant />
	</view>
</template>

<script>
	import { get, getSilent, put, post } from '../../utils/request.js'
	import { requireLogin, doLogout, clearAuth, updateUser } from '../../utils/auth.js'
	import { ROLE_TEXT, skillList, safeParse } from '../../utils/format.js'
	import { avatarText, copyText } from '../../utils/ui.js'

	const EMPTY_PROFILE = {
		realName: '',
		gender: '',
		city: '',
		education: '',
		school: '',
		major: '',
		workYears: 0,
		skills: '',
		selfIntro: ''
	}

	// 四个入口下面显示的那句话：数量拿到之前先写用途
	const COUNT_TEXT = {
		resume: n => (n ? n + ' 份简历' : '还没有简历'),
		applications: n => (n ? n + ' 条投递' : '还没有投递'),
		interviews: n => (n ? n + ' 场面试' : '暂无面试'),
		unread: n => (n ? n + ' 条未读' : '没有未读消息')
	}

	export default {
		data() {
			return {
				user: {},
				profile: Object.assign({}, EMPTY_PROFILE),
				genders: ['男', '女'],
				educations: ['大专', '本科', '硕士', '博士'],
				menus: [
					{ key: 'resume', title: '我的简历', desc: '上传、解析、设为默认', icon: '📄', tint: 'mi-blue', url: '/pages/seeker/resume' },
					{ key: 'applications', title: '我的投递', desc: '进度、匹配分、处理过程', icon: '📮', tint: 'mi-green', url: '/pages/seeker/applications' },
					{ key: 'interviews', title: '我的面试', desc: '面试时间与方式', icon: '🗓️', tint: 'mi-amber', url: '/pages/seeker/interviews' },
					{ key: 'unread', title: '消息通知', desc: '投递和面试的最新消息', icon: '🔔', tint: 'mi-rose', url: '/pages/common/messages' }
				],
				counts: {},
				resumes: [],
				editing: false,
				saving: false,
				filling: false,
				form: Object.assign({}, EMPTY_PROFILE, { phone: '', email: '' }),
				pwd: {
					oldPassword: '',
					newPassword: ''
				},
				showPwd: false,
				changingPwd: false
			}
		},
		computed: {
			roleText() {
				return ROLE_TEXT[this.user.role] || this.user.role || ''
			},
			// 档案卡上的只读字段
			fields() {
				const p = this.profile
				return [
					{ key: 'realName', label: '真实姓名', value: p.realName },
					{ key: 'gender', label: '性别', value: p.gender },
					{ key: 'city', label: '所在城市', value: p.city },
					{ key: 'education', label: '学历', value: p.education },
					{ key: 'school', label: '毕业院校', value: p.school },
					{ key: 'major', label: '专业', value: p.major },
					{ key: 'workYears', label: '工作年限', value: p.workYears ? p.workYears + ' 年' : '' }
				]
			},
			// 还空着的档案项（性别和工作年限不算，可以不填）
			missing() {
				return [
					!this.profile.realName && '姓名',
					!this.profile.city && '城市',
					!this.profile.education && '学历',
					!this.profile.school && '院校',
					!this.profile.major && '专业',
					!this.profile.skills && '技能',
					!this.profile.selfIntro && '自我介绍'
				].filter(Boolean)
			},
			// 已经解析成功的简历里排最前的那份（默认简历优先），用来补全档案
			parsedResume() {
				const parsed = this.resumes.filter(r => r.status === 'PARSED')
				return parsed.find(r => r.isDefault === 1) || parsed[0] || null
			}
		},
		onShow() {
			if (!requireLogin('SEEKER')) return
			this.load()
		},
		methods: {
			skillList,
			avatarText,
			copyText,
			menuDesc(m) {
				const n = this.counts[m.key]
				return n == null ? m.desc : COUNT_TEXT[m.key](n)
			},
			go(url) {
				uni.navigateTo({ url })
			},
			load() {
				get('/user/auth/info').then(data => {
					this.user = data.user || {}
					updateUser(this.user)
					this.profile = Object.assign({}, EMPTY_PROFILE, data.seekerProfile || {})
					this.loadCounts()
				}).catch(() => {})
			},
			// 四个入口卡片上的数量
			loadCounts() {
				getSilent('/biz/resumes/my').then(list => {
					this.resumes = list || []
					this.counts.resume = this.resumes.length
				}).catch(() => {})
				getSilent('/biz/applications/my').then(list => {
					this.counts.applications = (list || []).length
				}).catch(() => {})
				getSilent('/biz/interviews/my').then(list => {
					this.counts.interviews = (list || []).length
				}).catch(() => {})
				getSilent('/biz/notifications/unread-count').then(r => {
					this.counts.unread = (r && r.count) || 0
				}).catch(() => {})
			},
			// 打开编辑弹窗：把当前的档案和账号联系方式带进去
			openEdit() {
				this.form = Object.assign({}, EMPTY_PROFILE, this.profile, {
					workYears: this.profile.workYears ? String(this.profile.workYears) : '',
					phone: this.user.phone || '',
					email: this.user.email || ''
				})
				this.editing = true
			},
			save() {
				if (this.saving) return
				const phone = this.form.phone.trim()
				const email = this.form.email.trim()
				if (phone && !/^1\d{10}$/.test(phone)) {
					uni.showToast({ title: '手机号格式不对：应为 11 位数字，以 1 开头', icon: 'none' })
					return
				}
				if (email && !/^[\w.+-]+@[\w-]+(\.[\w-]+)+$/.test(email)) {
					uni.showToast({ title: '邮箱格式不对', icon: 'none' })
					return
				}
				this.saving = true
				put('/user/profile/seeker', {
					realName: this.form.realName.trim(),
					gender: this.form.gender,
					city: this.form.city.trim(),
					education: this.form.education,
					school: this.form.school.trim(),
					major: this.form.major.trim(),
					workYears: this.form.workYears ? Number(this.form.workYears) : 0,
					skills: this.form.skills.trim(),
					selfIntro: this.form.selfIntro,
					phone,
					email
				}).then(() => {
					this.saving = false
					this.editing = false
					uni.showToast({ title: '保存成功', icon: 'success' })
					this.load()
				}).catch(() => {
					this.saving = false
				})
			},
			// 用简历的解析结果补上档案里还空着的项（上传简历成功后会自动做一次，这里给档案还是不全的人手动补）
			fillFromResume() {
				if (this.filling) return
				const resume = this.parsedResume
				if (!resume) return
				this.filling = true
				post('/user/profile/seeker/fill', safeParse(resume.parsedJson) || {}).then(r => {
					this.filling = false
					const filled = (r && r.filled) || []
					uni.showToast({
						title: filled.length ? '已补全档案：' + filled.join('、') : '简历里没有可以补全的信息',
						icon: 'none',
						duration: 2500
					})
					this.load()
				}).catch(() => {
					this.filling = false
				})
			},
			changePwd() {
				if (!this.pwd.oldPassword || !this.pwd.newPassword) {
					uni.showToast({ title: '请填写原密码和新密码', icon: 'none' })
					return
				}
				if (this.changingPwd) return
				this.changingPwd = true
				put('/user/profile/password', this.pwd).then(() => {
					this.changingPwd = false
					uni.showToast({ title: '密码已修改，请重新登录', icon: 'none' })
					clearAuth()
					setTimeout(() => {
						uni.reLaunch({ url: '/pages/login/login' })
					}, 800)
				}).catch(() => {
					this.changingPwd = false
				})
			},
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
	.profile-hero {
		background: linear-gradient(135deg, #1e1b4b 0%, #4338ca 55%, #7c3aed 100%);
		border-radius: var(--radius-lg);
		color: #fff;
		padding: 20px;
		margin-bottom: 14px;
		box-shadow: 0 18px 40px -18px rgba(67, 56, 202, 0.6);
	}

	.p-avatar {
		width: 58px;
		height: 58px;
		border-radius: 18px;
		background: rgba(255, 255, 255, 0.18);
		border: 1px solid rgba(255, 255, 255, 0.3);
		color: #fff;
		font-size: 24px;
		font-weight: 800;
		display: flex;
		align-items: center;
		justify-content: center;
		flex-shrink: 0;
		margin-right: 14px;
	}

	.p-name {
		font-size: 20px;
		font-weight: 800;
	}

	.p-meta {
		font-size: 12.5px;
		opacity: 0.85;
		margin-top: 4px;
	}

	.p-role {
		background: rgba(255, 255, 255, 0.18);
		border-radius: 999px;
		padding: 1px 8px;
		margin-right: 6px;
	}

	/* 主界面只读，右上角给出唯一的编辑入口 */
	.p-edit {
		flex-shrink: 0;
		align-self: flex-start;
		font-size: 12.5px;
		font-weight: 600;
		padding: 6px 12px;
		border-radius: 999px;
		background: rgba(255, 255, 255, 0.16);
		border: 1px solid rgba(255, 255, 255, 0.32);
		cursor: pointer;
		transition: background 0.2s var(--ease);
	}

	@media (hover: hover) {
		.p-edit:hover {
			background: rgba(255, 255, 255, 0.28);
		}
	}

	.p-contacts {
		display: flex;
		gap: 8px;
		margin-top: 14px;
	}

	.p-contact {
		flex: 1;
		min-width: 0;
		display: flex;
		align-items: center;
		gap: 6px;
		font-size: 12.5px;
		background: rgba(255, 255, 255, 0.12);
		border: 1px solid rgba(255, 255, 255, 0.16);
		border-radius: 12px;
		padding: 7px 10px;
		overflow: hidden;
	}

	.pc-text {
		flex: 1;
		min-width: 0;
		white-space: nowrap;
		overflow: hidden;
		text-overflow: ellipsis;
	}

	/* 一键复制的小按钮 */
	.pc-copy {
		flex-shrink: 0;
		font-size: 11px;
		font-weight: 600;
		padding: 2px 8px;
		border-radius: 999px;
		background: rgba(255, 255, 255, 0.92);
		color: #4338ca;
		cursor: pointer;
		transition: transform 0.15s var(--ease);
	}

	.pc-copy:active {
		transform: scale(0.92);
	}

	/* 四个入口：窄屏两列，宽屏一行四个 */
	.quick-grid {
		display: grid;
		grid-template-columns: repeat(2, 1fr);
		gap: 12px;
		margin-bottom: 14px;
	}

	@media (min-width: 760px) {
		.quick-grid {
			grid-template-columns: repeat(4, 1fr);
		}
	}

	.quick-card {
		display: flex;
		align-items: center;
		gap: 10px;
		background: #fff;
		border: 1px solid var(--line);
		border-radius: 16px;
		padding: 14px;
		box-shadow: var(--shadow-sm);
		cursor: pointer;
		position: relative;
		overflow: hidden;
		transition: transform 0.2s var(--ease), box-shadow 0.2s var(--ease), border-color 0.2s var(--ease);
	}

	/* 右上角一点浅色，每张卡片跟着图标同色 */
	.quick-card::after {
		content: '';
		position: absolute;
		right: -20px;
		top: -20px;
		width: 56px;
		height: 56px;
		border-radius: 50%;
		background: var(--brand-soft);
		opacity: 0.8;
		pointer-events: none;
	}

	/* 只有支持鼠标悬停的设备才有 hover（触屏上点一下会一直停在 hover 态） */
	@media (hover: hover) {
		.quick-card:hover {
			transform: translateY(-3px);
			box-shadow: var(--shadow-md);
			border-color: var(--brand-line);
		}

		.quick-card:hover .menu-icon {
			transform: scale(1.08) rotate(-4deg);
		}

		.quick-card:hover .quick-arrow {
			color: var(--brand);
			transform: translateX(2px);
		}
	}

	.quick-card:active {
		transform: scale(0.98);
	}

	.quick-body {
		flex: 1;
		min-width: 0;
	}

	.quick-title {
		font-size: 14.5px;
		font-weight: 700;
		color: var(--ink);
	}

	.quick-desc {
		font-size: 11.5px;
		color: var(--muted);
		margin-top: 2px;
		white-space: nowrap;
		overflow: hidden;
		text-overflow: ellipsis;
	}

	.quick-arrow {
		flex-shrink: 0;
		font-size: 18px;
		color: var(--muted);
		transition: color 0.2s var(--ease), transform 0.2s var(--ease);
	}

	/* 档案只读展示 */
	.info-grid {
		display: grid;
		grid-template-columns: repeat(2, 1fr);
		gap: 10px 12px;
	}

	@media (min-width: 640px) {
		.info-grid {
			grid-template-columns: repeat(3, 1fr);
		}
	}

	.info-cell {
		min-width: 0;
		background: var(--fill);
		border: 1px solid var(--line);
		border-radius: 12px;
		padding: 10px 12px;
	}

	.info-k {
		font-size: 11.5px;
		color: var(--muted);
		margin-bottom: 3px;
	}

	.info-v {
		font-size: 14px;
		font-weight: 600;
		color: var(--ink);
		line-height: 1.6;
		word-break: break-all;
	}

	.info-empty {
		color: var(--muted);
		font-weight: 400;
	}

	.info-block {
		margin-top: 12px;
	}

	.info-block .info-k {
		margin-bottom: 6px;
	}

	.info-block .pre-wrap {
		font-size: 13.5px;
		font-weight: 400;
		color: var(--ink-2);
		background: var(--fill);
		border: 1px solid var(--line);
		border-radius: 12px;
		padding: 10px 12px;
	}

	.info-block .pre-wrap.info-empty {
		color: var(--muted);
	}

	.skill-preview {
		margin-top: 8px;
	}
</style>
