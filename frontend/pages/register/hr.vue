<template>
	<view class="page page-narrow">
		<view class="reg-head">
			<view class="reg-logo">🏢</view>
			<view class="reg-title">注册企业HR账号</view>
			<view class="reg-sub">发布岗位，用 AI 提升招聘效率</view>
		</view>
		<view class="card reg-card">
			<view class="form-grid">
				<view class="field">
					<view class="label req">用户名（3-20位）</view>
					<input class="input" v-model="form.username" placeholder="用于登录的用户名" />
				</view>
				<view class="field">
					<view class="label">HR昵称</view>
					<input class="input" v-model="form.nickname" placeholder="如：张招聘" />
				</view>
			</view>
			<view class="form-grid">
				<view class="field">
					<view class="label req">密码（6-20位）</view>
					<input class="input" password v-model="form.password" placeholder="请输入密码" />
					<!-- 密码强度：边输入边提示 -->
					<view class="pwd-meter" v-if="form.password">
						<view class="pwd-bars">
							<view class="pwd-bar" v-for="i in 3" :key="i" :class="{ on: i <= strength }"></view>
						</view>
						<text class="pwd-text">{{ strengthText }}</text>
					</view>
				</view>
				<view class="field">
					<view class="label req">确认密码</view>
					<input class="input" password v-model="confirmPassword" placeholder="请再次输入密码" />
					<view class="pwd-meter" v-if="confirmPassword">
						<text class="pwd-text" :class="{ ok: !passwordDiffers }">{{ passwordDiffers ? '两次输入的密码不一致' : '两次输入一致 ✓' }}</text>
					</view>
				</view>
			</view>
			<view class="field">
				<view class="label req">企业名称</view>
				<input class="input" v-model="form.companyName" placeholder="请输入所在企业名称" />
				<view class="hint" style="margin-top: 6px">注册后可以在「企业信息」里补充行业、规模和介绍</view>
			</view>
			<view class="form-grid">
				<view class="field">
					<view class="label">手机号</view>
					<input class="input" v-model="form.phone" placeholder="手机号" />
				</view>
				<view class="field">
					<view class="label">邮箱</view>
					<input class="input" v-model="form.email" placeholder="邮箱" />
				</view>
			</view>
			<button class="btn reg-btn" :loading="loading" :disabled="loading" @click="submit">注册并登录</button>
			<view class="links">已有账号？<text class="link" @click="back">去登录</text></view>
		</view>
	</view>
</template>

<script>
	import { post } from '../../utils/request.js'
	import { setAuth } from '../../utils/auth.js'

	export default {
		data() {
			return {
				form: {
					username: '',
					password: '',
					nickname: '',
					phone: '',
					email: '',
					companyName: ''
				},
				confirmPassword: '',
				loading: false
			}
		},
		computed: {
			// 密码强度 0-3：长度、字母数字混排、符号各算一档
			strength() {
				const value = this.form.password
				let level = 0
				if (value.length >= 6) level += 1
				if (/[a-zA-Z]/.test(value) && /\d/.test(value)) level += 1
				if (/[^a-zA-Z0-9]/.test(value)) level += 1
				return Math.min(3, level)
			},
			strengthText() {
				return ['太短', '弱', '一般', '较强'][this.strength]
			},
			passwordDiffers() {
				return !!this.confirmPassword && this.confirmPassword !== this.form.password
			}
		},
		methods: {
			submit() {
				const f = this.form
				if (!f.username || !f.password) {
					uni.showToast({ title: '请填写用户名和密码', icon: 'none' })
					return
				}
				if (f.password !== this.confirmPassword) {
					uni.showToast({ title: '两次输入的密码不一致', icon: 'none' })
					return
				}
				if (!f.companyName) {
					uni.showToast({ title: '请填写企业名称', icon: 'none' })
					return
				}
				if (this.loading) return
				this.loading = true
				post('/user/auth/register/hr', f).then(data => {
					this.loading = false
					setAuth(data)
					uni.showToast({ title: '注册成功', icon: 'success' })
					uni.reLaunch({ url: '/pages/hr/home' })
				}).catch(() => { this.loading = false })
			},
			back() {
				uni.navigateBack()
			}
		}
	}
</script>

<style>
	.reg-head {
		text-align: center;
		padding: 14px 0 18px;
	}

	.reg-logo {
		width: 60px;
		height: 60px;
		line-height: 60px;
		border-radius: 18px;
		background: linear-gradient(135deg, #fff7ed, #ffedd5);
		font-size: 28px;
		margin: 0 auto 10px;
		box-shadow: var(--shadow-sm);
	}

	.reg-title {
		font-size: 22px;
		font-weight: 800;
		color: var(--ink);
	}

	.reg-sub {
		font-size: 12.5px;
		color: var(--muted);
		margin-top: 4px;
	}

	.reg-card {
		padding: 24px 20px;
	}

	/* 密码强度条：三格，按强弱点亮红 / 黄 / 绿 */
	.pwd-meter {
		display: flex;
		align-items: center;
		gap: 8px;
		margin-top: 6px;
	}

	.pwd-bars {
		display: flex;
		gap: 4px;
		flex: 1;
	}

	.pwd-bar {
		flex: 1;
		height: 4px;
		border-radius: 999px;
		background: #eef1f6;
		transition: background 0.2s var(--ease);
	}

	.pwd-bar.on:nth-child(1) {
		background: #ef4444;
	}

	.pwd-bar.on:nth-child(2) {
		background: #f59e0b;
	}

	.pwd-bar.on:nth-child(3) {
		background: #10b981;
	}

	.pwd-text {
		font-size: 11.5px;
		color: var(--ink-3);
		white-space: nowrap;
	}

	.pwd-text.ok {
		color: #059669;
	}

	.reg-btn {
		width: 100%;
		height: 46px;
		line-height: 46px;
		padding: 0;
		margin: 8px auto 0;
	}

	.links {
		text-align: center;
		font-size: 12.5px;
		color: var(--muted);
		margin-top: 14px;
	}
</style>
