// “加载更多”式分页列表公用的一小段逻辑。页面里的数据约定为：
//   list（列表数组，可以换名字）、page（下一次要取的页码）、size（每页条数）、loading、hasMore、total
// 页面只需自己提供一个取某一页的请求：fetchPage(page) => Promise<{ records, total }>
//
//   load(reset) { return loadPage(this, reset, this.fetchPage) }
//   onShow()  { if (this.list.length) refreshPages(this, this.fetchPage); else this.load(true) }

// 回到页面时静默刷新，最多重新取这么多页（每页 5～10 条，已经翻得很深）；再多也只是回到第 10 页的位置
const REFRESH_PAGES = 10

// 每个页面各自一个请求序号：响应回来时对不上，说明期间用户又换了筛选，这次的结果就丢掉
const SEQ = new WeakMap()
const nextSeq = (vm) => {
	const seq = (SEQ.get(vm) || 0) + 1
	SEQ.set(vm, seq)
	return seq
}

/**
 * 取一页。
 * @param {Object} vm   页面实例
 * @param {boolean} reset  true：清空列表，从第一页重新取（换筛选、点搜索）；false：接着往后取一页（加载更多）
 * @param {Function} fetchPage  (page) => Promise<{ records, total }>
 * @param {string} listKey  列表在 data 里的名字，默认 list
 */
export function loadPage(vm, reset, fetchPage, listKey = 'list') {
	// 加载更多要等上一次取完；换筛选不用等，连续点两个城市也以最后一次为准
	if (!reset && vm.loading) return Promise.resolve()
	const seq = nextSeq(vm)
	if (reset) {
		vm.page = 1
		vm[listKey] = []
		vm.hasMore = false
	}
	vm.loading = true
	return fetchPage(vm.page).then(res => {
		if (seq !== SEQ.get(vm)) return
		vm.loading = false
		const records = res.records || []
		vm[listKey] = reset ? records : vm[listKey].concat(records)
		vm.total = res.total || 0
		vm.hasMore = vm[listKey].length < vm.total
		if (vm.hasMore) vm.page += 1
	}).catch(() => {
		if (seq !== SEQ.get(vm)) return
		vm.loading = false
	})
}

/**
 * 回到页面时用：把已经加载的几页按原样再取一遍（数据可能变了），
 * 新数据到了才整体替换，期间旧列表照常显示——所以不会闪一下骨架屏，滚动位置也保得住。
 * @param {Object} vm 页面实例
 * @param {Function} fetchPage (page) => Promise<{ records, total }>，筛选条件由页面闭包带上
 * @param {string} listKey 列表在 data 里的名字，默认 list
 */
export function refreshPages(vm, fetchPage, listKey = 'list') {
	const seq = nextSeq(vm)
	// 已经取回几页：按条数折算，比只看页码可靠（最后一页刚好取完时页码不会再加一）
	const byCount = vm.size ? Math.ceil(vm[listKey].length / vm.size) : 0
	const loaded = Math.min(Math.max(1, byCount, vm.page - 1), REFRESH_PAGES)
	const ask = []
	for (let p = 1; p <= loaded; p++) ask.push(fetchPage(p))
	return Promise.all(ask).then(list => {
		if (seq !== SEQ.get(vm)) return
		const records = []
		list.forEach(r => records.push(...(r.records || [])))
		vm[listKey] = records
		vm.total = (list[0] && list[0].total) || 0
		vm.hasMore = records.length < vm.total
		vm.page = loaded + 1
	}).catch(() => {})
}
