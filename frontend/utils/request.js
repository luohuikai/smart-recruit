import { BASE_URL } from './config.js'

// 普通接口最多等多久（毫秒）。不给的话用框架默认的 60 秒，接口卡住时页面要干等一分钟才知道出事了
export const TIMEOUT = 15000
// 要等大模型生成的接口（解析简历、评价、推荐、出题、文字面试、复核）：模型本身就要想十几秒，单独放宽
export const AI_TIMEOUT = 120000

/**
 * 通用请求封装：自动携带 JWT Token，统一处理业务码与 401。
 * options.silent 为 true 时失败不弹提示（轮询类的请求用，否则每次失败都会弹一次），由调用方自己处理
 * options.timeout 为超时毫秒数，不传按 TIMEOUT；等大模型的接口传 AI_TIMEOUT
 */
export function request(options) {
	return new Promise((resolve, reject) => {
		const token = uni.getStorageSync('token')
		uni.request({
			url: BASE_URL + options.url,
			method: options.method || 'GET',
			data: options.data || {},
			timeout: options.timeout || TIMEOUT,
			header: {
				'Content-Type': 'application/json',
				...(token ? { Authorization: 'Bearer ' + token } : {})
			},
			success: (res) => {
				const body = res.data || {}
				if (res.statusCode === 401 || body.code === 401) {
					uni.removeStorageSync('token')
					uni.removeStorageSync('user')
					uni.removeStorageSync('companyId')
					uni.reLaunch({ url: '/pages/login/login' })
					reject(new Error(body.message || '未登录'))
					return
				}
				if (body.code === 200) {
					resolve(body.data)
				} else {
					const msg = body.message || '请求失败'
					if (!options.silent) uni.showToast({ title: msg, icon: 'none' })
					const error = new Error(msg)
					error.code = body.code
					reject(error)
				}
			},
			fail: (err) => {
				// 超时和网络不通分开说：超时多半是接口慢（例如在等大模型），网络不通是后端没起来
				const timedOut = /timeout|timed?\s?out/i.test(String(err && err.errMsg || ''))
				if (!options.silent) {
					uni.showToast({
						title: timedOut ? '请求超时，请稍后重试' : '网络异常，请检查后端服务是否启动',
						icon: 'none'
					})
				}
				const error = new Error(timedOut ? '请求超时，请稍后重试' : '网络异常，请检查后端服务是否启动')
				error.code = timedOut ? 'TIMEOUT' : 'NETWORK'
				error.raw = err
				reject(error)
			}
		})
	})
}

/** opts.timeout：超时毫秒数 */
export const get = (url, data, opts) => request(Object.assign({ url, method: 'GET', data }, opts))
/** 失败不弹提示的 GET：高频轮询用，调用方自己决定失败时怎么办 */
export const getSilent = (url, data, opts) => request(Object.assign({ url, method: 'GET', data, silent: true }, opts))
export const post = (url, data, opts) => request(Object.assign({ url, method: 'POST', data }, opts))
export const put = (url, data, opts) => request(Object.assign({ url, method: 'PUT', data }, opts))
export const del = (url, opts) => request(Object.assign({ url, method: 'DELETE' }, opts))

/** 上传简历文件到 /biz/resumes/upload */
export function uploadResume(filePath) {
	return new Promise((resolve, reject) => {
		const token = uni.getStorageSync('token')
		uni.uploadFile({
			url: BASE_URL + '/biz/resumes/upload',
			filePath,
			name: 'file',
			timeout: AI_TIMEOUT,
			header: token ? { Authorization: 'Bearer ' + token } : {},
			success: (res) => {
				try {
					const body = JSON.parse(res.data)
					if (body.code === 200) {
						resolve(body.data)
					} else {
						uni.showToast({ title: body.message || '上传失败', icon: 'none' })
						reject(new Error(body.message || '上传失败'))
					}
				} catch (e) {
					uni.showToast({ title: '上传响应解析失败', icon: 'none' })
					reject(e)
				}
			},
			fail: (err) => {
				uni.showToast({ title: '上传失败', icon: 'none' })
				reject(err)
			}
		})
	})
}
