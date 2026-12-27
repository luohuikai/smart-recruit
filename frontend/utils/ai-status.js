import { getSilent } from './request.js'

/**
 * 取大模型接入状态：对话模型、向量化模型配的是哪个，智能服务在不在运行。
 * 这个接口只看配置、不调用大模型，首页每次打开都可以调。
 * 拿不到（智能服务没在运行、网络不通）就当没在运行，调用方不用再写 catch
 */
export function loadAiStatus() {
	return getSilent('/biz/ai/status', undefined, { timeout: 5000 }).then(status => {
		return status && typeof status === 'object' ? status : { agentService: 'DOWN' }
	}).catch(() => ({ agentService: 'DOWN' }))
}
