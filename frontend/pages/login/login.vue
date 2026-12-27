<template>
	<view class="login-page">
		<view class="login-shell">
			<!-- 左侧品牌区 -->
			<view class="brand-panel">
				<view class="brand-glow g1"></view>
				<view class="brand-glow g2"></view>
				<view class="brand-top">
					<view class="brand-logo">招</view>
					<view class="brand-badge">AI 智能招聘平台</view>
				</view>
				<!-- 标题分两行。不用 <br />：小程序端不支持这个标签 -->
				<view class="brand-title"><text>智能招聘与</text><text class="brand-line">面试评估系统</text></view>
				<view class="brand-sub">AI 驱动 · 精准匹配 · 高效招聘</view>

				<view class="brand-features">
					<view class="feature-item">
						<view class="feature-icon">⚡</view>
						<view>
							<view class="feature-title">简历智能解析</view>
							<view class="feature-desc">上传 PDF / Word 简历，自动抽取结构化信息</view>
						</view>
					</view>
					<view class="feature-item">
						<view class="feature-icon">🎯</view>
						<view>
							<view class="feature-title">岗位智能推荐与匹配</view>
							<view class="feature-desc">结合简历与岗位要求计算匹配度，推荐合适的岗位</view>
						</view>
					</view>
					<view class="feature-item">
						<view class="feature-icon">🤖</view>
						<view>
							<view class="feature-title">AI 面试题与面试评价</view>
							<view class="feature-desc">自动生成针对性面试题，多维度评估候选人</view>
						</view>
					</view>
				</view>

				<view class="brand-foot">智能招聘与面试评估系统 · 求职者 / 企业HR / 管理员 三端平台</view>
			</view>

			<!-- 右侧登录卡片 -->
			<view class="login-card">
				<view class="login-welcome">欢迎回来 👋</view>
				<view class="login-hint">请选择身份并登录你的账号</view>

				<view class="role-tabs">
					<view v-for="r in roles" :key="r.value" class="role-tab" :class="{ active: role === r.value }" @click="role = r.value">
						<text class="role-ico">{{ r.icon }}</text>{{ r.label }}
					</view>
				</view>

				<view class="field">
					<view class="label">用户名</view>
					<view class="input-box">
						<text class="input-box-ico">👤</text>
						<input class="input-box-input" v-model="username" placeholder="请输入用户名" />
					</view>
				</view>
				<view class="field">
					<view class="label">密码</view>
					<view class="input-box">
						<text class="input-box-ico">🔒</text>
						<input class="input-box-input" v-model="password" :password="!showPwd" placeholder="请输入密码" @confirm="doLogin" />
						<text class="input-box-act" @click="showPwd = !showPwd">{{ showPwd ? '隐藏' : '显示' }}</text>
					</view>
				</view>
				<view class="row between" style="margin-bottom: 16px">
					<view class="remember" @click="remember = !remember">
						<text class="remember-box" :class="{ on: remember }">{{ remember ? '✓' : '' }}</text>记住用户名
					</view>
				</view>
				<button class="btn login-btn" :loading="loading" :disabled="loading" @click="doLogin">登 录</button>

				<view class="links" v-if="role === 'SEEKER'">
					还没有账号？<text class="link" @click="go('/pages/register/seeker')">注册求职者</text>
				</view>
				<view class="links" v-if="role === 'HR'">
					还没有账号？<text class="link" @click="go('/pages/register/hr')">注册企业HR</text>
				</view>

				<view class="demo-box">
					<view class="demo-title">演示账号 · 点击自动填充</view>
					<view class="demo-chip" @click="fill('seeker01', '123456', 'SEEKER')">
						<text class="chip-role seeker">求职者</text>seeker01 / 123456
					</view>
					<view class="demo-chip" @click="fill('hr01', '123456', 'HR')">
						<text class="chip-role hr">企业HR</text>hr01 / 123456
					</view>
					<view class="demo-chip" @click="fill('admin', 'admin123', 'ADMIN')">
						<text class="chip-role admin">管理员</text>admin / admin123
					</view>
				</view>
			</view>
		</view>
	</view>
</template>

<script>
	import { post } from '../../utils/request.js'
	import { setAuth, homeByRole } from '../../utils/auth.js'

	export default {
		data() {
			return {
				roles: [{
					label: '求职者',
					value: 'SEEKER',
					icon: '👤'
				}, {
					label: '企业HR',
					value: 'HR',
					icon: '🏢'
				}, {
					label: '管理员',
					value: 'ADMIN',
					icon: '🛡️'
				}],
				role: 'SEEKER',
				username: '',
				password: '',
				showPwd: false,
				remember: false,
				loading: false
			}
		},
		onLoad() {
			// 上次勾了“记住用户名”的，这次直接带出来
			const last = uni.getStorageSync('lastUsername')
			if (last) {
				this.username = last
				this.remember = true
			}
		},
		methods: {
			doLogin() {
				if (!this.username || !this.password) {
					uni.showToast({
						title: '请输入用户名和密码',
						icon: 'none'
					})
					return
				}
				if (this.loading) return
				this.loading = true
				post('/user/auth/login', {
					username: this.username,
					password: this.password
				}).then(data => {
					this.loading = false
					if (data.user.role !== this.role) {
						uni.showToast({
							title: '该账号不是所选角色，请切换身份',
							icon: 'none'
						})
						return
					}
					if (this.remember) {
						uni.setStorageSync('lastUsername', this.username)
					} else {
						uni.removeStorageSync('lastUsername')
					}
					setAuth(data)
					uni.reLaunch({
						url: homeByRole(data.user.role)
					})
				}).catch(() => {
					this.loading = false
				})
			},
			// 点演示账号：填上用户名密码，身份也一起切过去，省得再选一次
			fill(u, p, role) {
				this.username = u
				this.password = p
				if (role) this.role = role
			},
			go(url) {
				uni.navigateTo({
					url
				})
			}
		}
	}
</script>

<style>
	/* 这个页面不显示原生导航栏（pages.json 里是 custom），状态栏的高度由 uni-app 用这个变量给出 */
	.login-page {
		min-height: 100vh;
		display: flex;
		align-items: center;
		justify-content: center;
		padding: calc(var(--status-bar-height) + 20px) 16px 28px;
		box-sizing: border-box;
		background:
			radial-gradient(800px 420px at 12% 8%, rgba(99, 102, 241, 0.16), transparent 60%),
			radial-gradient(700px 420px at 88% 92%, rgba(168, 85, 247, 0.14), transparent 60%),
			#f4f6fb;
	}

	.login-shell {
		display: flex;
		flex-direction: column;
		width: 100%;
		max-width: 1120px;
		border-radius: 24px;
		overflow: hidden;
		background: #fff;
		box-shadow: 0 30px 80px -30px rgba(15, 23, 42, 0.35);
		animation: pageIn 0.45s var(--ease) backwards;
	}

	/* 品牌区 */
	.brand-panel {
		position: relative;
		overflow: hidden;
		background: linear-gradient(150deg, #1e1b4b 0%, #4338ca 52%, #7c3aed 100%);
		color: #fff;
		padding: 28px 24px;
		display: flex;
		flex-direction: column;
	}

	.brand-glow {
		position: absolute;
		border-radius: 50%;
		pointer-events: none;
	}

	.g1 {
		width: 300px;
		height: 300px;
		right: -100px;
		top: -120px;
		background: radial-gradient(circle, rgba(216, 180, 254, 0.45), rgba(216, 180, 254, 0) 70%);
	}

	.g2 {
		width: 260px;
		height: 260px;
		left: -110px;
		bottom: -110px;
		background: radial-gradient(circle, rgba(56, 189, 248, 0.32), rgba(56, 189, 248, 0) 70%);
	}

	.brand-top {
		position: relative;
		display: flex;
		align-items: center;
		gap: 10px;
	}

	.brand-logo {
		width: 42px;
		height: 42px;
		border-radius: 12px;
		background: rgba(255, 255, 255, 0.16);
		border: 1px solid rgba(255, 255, 255, 0.25);
		font-weight: 800;
		font-size: 20px;
		display: flex;
		align-items: center;
		justify-content: center;
		backdrop-filter: blur(4px);
	}

	.brand-badge {
		font-size: 11px;
		letter-spacing: 1px;
		padding: 4px 10px;
		border-radius: 999px;
		background: rgba(255, 255, 255, 0.12);
		border: 1px solid rgba(255, 255, 255, 0.18);
	}

	.brand-title {
		position: relative;
		font-size: 32px;
		line-height: 1.25;
		font-weight: 800;
		letter-spacing: 0.5px;
		margin-top: 28px;
	}

	/* 标题的第二行另起一行 */
	.brand-line {
		display: block;
	}

	.brand-sub {
		position: relative;
		font-size: 13.5px;
		opacity: 0.82;
		margin-top: 10px;
		letter-spacing: 0.6px;
	}

	.brand-features {
		position: relative;
		margin-top: 26px;
		display: flex;
		flex-direction: column;
		gap: 14px;
	}

	.feature-item {
		display: flex;
		gap: 12px;
		align-items: flex-start;
		font-size: 13px;
	}

	.feature-icon {
		width: 34px;
		height: 34px;
		flex-shrink: 0;
		border-radius: 10px;
		background: rgba(255, 255, 255, 0.12);
		display: flex;
		align-items: center;
		justify-content: center;
		font-size: 16px;
	}

	.feature-title {
		font-weight: 600;
		font-size: 13.5px;
	}

	.feature-desc {
		font-size: 12px;
		opacity: 0.76;
		margin-top: 2px;
	}

	.brand-foot {
		position: relative;
		margin-top: auto;
		padding-top: 24px;
		font-size: 11px;
		opacity: 0.5;
		letter-spacing: 0.5px;
	}

	/* 登录卡片 */
	.login-card {
		background: #fff;
		padding: 28px 22px;
		display: flex;
		flex-direction: column;
		justify-content: center;
	}

	.login-welcome {
		font-size: 24px;
		font-weight: 800;
		color: var(--ink);
	}

	.login-hint {
		font-size: 13px;
		color: var(--muted);
		margin: 6px 0 20px;
	}

	.role-tabs {
		display: flex;
		background: var(--fill);
		padding: 4px;
		border-radius: 12px;
		margin-bottom: 18px;
		gap: 4px;
	}

	.role-tab {
		flex: 1;
		text-align: center;
		padding: 9px 0;
		font-size: 13px;
		color: var(--ink-3);
		border-radius: 9px;
		transition: all 0.2s var(--ease);
		cursor: pointer;
		white-space: nowrap;
	}

	.role-tab:active {
		transform: scale(0.97);
	}

	.role-tab.active {
		background: #fff;
		color: var(--brand);
		font-weight: 600;
		box-shadow: 0 3px 10px rgba(15, 23, 42, 0.08);
	}

	.role-ico {
		margin-right: 4px;
	}

	.field {
		margin-bottom: 14px;
	}

	.remember {
		display: flex;
		align-items: center;
		gap: 6px;
		font-size: 12.5px;
		color: var(--ink-3);
		cursor: pointer;
	}

	.remember-box {
		width: 18px;
		height: 18px;
		border-radius: 5px;
		border: 1px solid var(--brand-line);
		background: #fff;
		color: #fff;
		font-size: 11px;
		line-height: 16px;
		text-align: center;
		box-sizing: border-box;
	}

	.remember-box.on {
		background: var(--brand);
		border-color: var(--brand);
	}

	.login-btn {
		width: 100%;
		height: 46px;
		line-height: 46px;
		font-size: 15px;
		padding: 0;
		margin: 4px auto 0;
	}

	.links {
		text-align: center;
		font-size: 12.5px;
		color: var(--muted);
		margin-top: 14px;
	}

	.demo-box {
		margin-top: 20px;
		background: #f8f9ff;
		border: 1px dashed #dbe3ff;
		border-radius: 12px;
		padding: 12px 14px;
	}

	.demo-title {
		font-size: 11px;
		color: var(--muted);
		letter-spacing: 0.5px;
		margin-bottom: 4px;
	}

	.demo-chip {
		display: flex;
		align-items: center;
		gap: 8px;
		font-size: 12.5px;
		color: var(--ink-2);
		padding: 6px 8px;
		margin: 0 -8px;
		border-radius: 8px;
		cursor: pointer;
		transition: background 0.15s var(--ease), color 0.15s var(--ease);
	}

	.demo-chip:active {
		background: var(--brand-soft);
		color: var(--brand);
	}

	/* 悬停效果只给有鼠标的设备；触屏上点一下会一直停在 hover 态 */
	@media (hover: hover) {
		.demo-chip:hover {
			background: var(--brand-soft);
			color: var(--brand);
		}
	}

	.chip-role {
		font-size: 11px;
		padding: 1px 8px;
		border-radius: 999px;
		background: #eef2ff;
		color: #4f46e5;
	}

	.chip-role.hr {
		background: #fff7ed;
		color: #ea580c;
	}

	.chip-role.admin {
		background: #f5f3ff;
		color: #7c3aed;
	}

	/* 桌面端：左右分栏 */
	@media (min-width: 900px) {
		.login-shell {
			flex-direction: row;
			min-height: 600px;
		}

		.brand-panel {
			flex: 1.15;
			padding: 44px;
		}

		.brand-title {
			font-size: 40px;
			margin-top: 40px;
		}

		.login-card {
			width: 460px;
			flex-shrink: 0;
			padding: 44px 40px;
		}
	}
</style>
