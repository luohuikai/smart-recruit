// 界面上的小交互，和业务无关：数字滚动、按名字给头像配色、复制到剪贴板

// 正在进行的数字滚动，按页面实例和字段名记着；页面隐藏或重复触发时先停掉上一次
const timers = new WeakMap()

/**
 * 让 vm[key] 这个对象里的每个数字从 0 滚到目标值（约 0.6 秒）。统计卡片用。
 * 例：countUp(this, 'shown', { publishedJobs: 3, offerCount: 2 })
 * vm[key] 要先在 data 里声明成对象。
 */
export function countUp(vm, key, target, duration = 600) {
	if (!vm || !key) return
	let map = timers.get(vm)
	if (!map) {
		map = {}
		timers.set(vm, map)
	}
	if (map[key]) clearTimeout(map[key])
	const names = Object.keys(target || {})
	const start = Date.now()
	const tick = () => {
		const p = Math.min(1, (Date.now() - start) / duration)
		// 先快后慢
		const eased = 1 - Math.pow(1 - p, 3)
		const next = {}
		names.forEach((name) => {
			next[name] = Math.round((target[name] || 0) * eased)
		})
		vm[key] = next
		if (p < 1) {
			map[key] = setTimeout(tick, 16)
		} else {
			delete map[key]
		}
	}
	tick()
}

/** 页面隐藏或卸载时调用，停掉还没滚完的数字 */
export function stopCountUp(vm) {
	const map = timers.get(vm)
	if (!map) return
	Object.keys(map).forEach((key) => clearTimeout(map[key]))
	timers.delete(vm)
}

/** 头像里显示的字：取第一个字，英文名取首字母并大写 */
export function avatarText(name) {
	const text = String(name || '').trim()
	if (!text) return '?'
	const first = text.charAt(0)
	return /[a-z]/i.test(first) ? first.toUpperCase() : first
}

/**
 * 按名字给头像选一种底色（av-0 到 av-7），同名的人在每个页面上颜色都一样。
 * 配合 App.vue 里的 .avatar 使用：<view class="avatar" :class="avatarTint(name)">{{ avatarText(name) }}</view>
 */
export function avatarTint(name) {
	const text = String(name || '')
	if (!text) return 'av-7'
	let hash = 0
	for (let i = 0; i < text.length; i++) {
		hash = (hash * 31 + text.charCodeAt(i)) >>> 0
	}
	return 'av-' + (hash % 7)
}

/** 复制到剪贴板。uni-app 在 App 和 H5 上成功后会自己弹“内容已复制”，这里不再重复提示 */
export function copyText(text) {
	if (!text) return
	uni.setClipboardData({
		data: String(text),
		fail: () => {
			uni.showToast({ title: '复制失败', icon: 'none' })
		}
	})
}
