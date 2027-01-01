<template>
	<view class="page page-narrow">
		<!-- 预览：和求职者在岗位详情里看到的一致，随下面的表单实时变化 -->
		<view class="card card-tint preview">
			<view class="row">
				<view class="avatar avatar-lg" :class="avatarTint(form.name)">{{ avatarText(form.name) }}</view>
				<view class="flex1">
					<view class="company-name">{{ form.name || '企业名称' }}</view>
						<view class="row wrap company-tags">
							<text class="tag tag-purple" v-if="form.nature">{{ form.nature }}</text>
							<text class="tag tag-gray" v-if="form.industry">{{ form.industry }}</text>
							<text class="tag tag-gray" v-if="form.scale">{{ form.scale }}</text>
							<text class="tag tag-gray" v-if="form.city">{{ form.city }}</text>
							<text class="tag tag-gray" v-if="!form.industry && !form.scale && !form.city && !form.nature">行业 · 规模 · 城市</text>
						</view>
				</view>
			</view>
			<view class="preview-line" v-if="form.address">📍 {{ form.address }}</view>
			<view class="preview-desc" v-if="form.description">{{ form.description }}</view>
			<view class="tiny" style="margin-top: 10px">↑ 求职者在岗位详情里看到的企业信息，会随下面的表单实时变化</view>
		</view>

		<view class="card">
			<view class="card-head">
				<view class="section-title"><text class="sec-bar"></text>企业信息</view>
			</view>
			<view class="form-grid">
				<view class="field">
					<view class="label req">企业名称</view>
					<input class="input" v-model="form.name" placeholder="企业名称" />
				</view>
				<view class="field">
					<view class="label">所属行业</view>
					<input class="input" v-model="form.industry" placeholder="如：互联网 / 企业服务" />
				</view>
				<view class="field">
					<view class="label">企业规模</view>
					<input class="input" v-model="form.scale" placeholder="如：50-100人" />
				</view>
				<view class="field">
					<view class="label">公司性质</view>
					<!-- 求职者首页可以按公司性质筛岗位；再点一次已经选中的就取消 -->
					<view class="chips">
						<text class="chip" v-for="n in natures" :key="n" :class="{ active: form.nature === n }"
							@click="form.nature = form.nature === n ? '' : n">{{ n }}</text>
					</view>
				</view>
				<view class="field">
					<view class="label">所在城市</view>
					<input class="input" v-model="form.city" placeholder="如：杭州" />
				</view>
				<view class="field">
					<view class="label">企业地址</view>
					<input class="input" v-model="form.address" placeholder="详细地址" />
				</view>
				<view class="field">
					<view class="label">官网</view>
					<input class="input" v-model="form.website" placeholder="https://" />
				</view>
			</view>
			<view class="label">企业介绍</view>
			<textarea class="textarea" v-model="form.description" :maxlength="300" placeholder="企业简介：做什么业务、有什么产品、团队氛围如何" />
			<view class="row between" style="margin: -8px 0 14px">
				<text class="tiny">好的介绍能让更多求职者愿意投递</text>
				<text class="tiny">{{ form.description.length }} / 300</text>
			</view>
			<button class="btn" :loading="saving" @click="save">保存企业信息</button>
		</view>
		<!-- 智能助手：右下角悬浮入口 -->
		<assistant />
	</view>
</template>

<script>
	import { get, put } from '../../utils/request.js'
	import { requireLogin } from '../../utils/auth.js'
	import { avatarText, avatarTint } from '../../utils/ui.js'

	export default {
		data() {
			return {
				// 和后端 CompanyNatures 里的五项一致
				natures: ['外资', '国企', '民营', '政府机关', '事业单位'],
				form: {
					name: '',
					industry: '',
					scale: '',
					nature: '',
					city: '',
					address: '',
					website: '',
					description: ''
				},
				saving: false
			}
		},
		onShow() {
			if (!requireLogin('HR')) return
			get('/user/profile/company').then(c => {
				this.form = {
					name: c.name || '',
					industry: c.industry || '',
					scale: c.scale || '',
					nature: c.nature || '',
					city: c.city || '',
					address: c.address || '',
					website: c.website || '',
					description: c.description || ''
				}
			}).catch(() => {})
		},
		methods: {
			avatarText,
			avatarTint,
			save() {
				if (!this.form.name) {
					uni.showToast({ title: '请填写企业名称', icon: 'none' })
					return
				}
				if (this.saving) return
				this.saving = true
				put('/user/profile/company', this.form).then(() => {
					this.saving = false
					uni.showToast({ title: '保存成功', icon: 'success' })
				}).catch(() => {
					this.saving = false
				})
			}
		}
	}
</script>

<style>
	.company-name {
		font-size: 17px;
		font-weight: 800;
	}

	.company-tags {
		margin-top: 4px;
	}

	.company-tags .tag {
		margin-bottom: 0;
	}

	.preview-line {
		font-size: 12.5px;
		color: var(--ink-3);
		margin-top: 12px;
	}

	.preview-desc {
		font-size: 12.5px;
		color: var(--ink-3);
		line-height: 1.8;
		margin-top: 8px;
		white-space: pre-wrap;
	}
</style>
