// 浏览器预览的装载器：模拟 uni-app 的全局 API 和页面生命周期，把页面组件真正挂载起来，可以点、可以输入。
// 这是 scripts/frontend-check/preview/build.mjs 用的源文件，会被复制到生成的预览页里。
import * as mock from './mock.js';

const params = new URLSearchParams(location.search);
const NAV = params.get('nav') !== '0';
const SHOW_LOG = params.get('log') !== '0';
// uni-app 的内置组件标签：都当作普通自定义元素渲染，不做任何转换
const UNI_TAGS = new Set(('view,text,image,scroll-view,picker,swiper,swiper-item,navigator,cover-view,cover-image,rich-text,progress,form,' +
    'checkbox,checkbox-group,radio,radio-group,switch,slider,picker-view,picker-view-column,movable-view,movable-area,canvas,map,video,camera,' +
    'web-view,ad,open-data,page-meta,navigation-bar,match-media,page-container,root-portal,list-view,sticky-section,sticky-header,grid-view,' +
    'nested-scroll-header,nested-scroll-body,editor,keyboard-accessory,official-account,live-player,span').split(','));

const store = {};
const consoleLines = [];
function note(text) {
    consoleLines.push(text);
    window.dispatchEvent(new CustomEvent('api-log', { detail: null }));
}

// '/pages/seeker/job-detail?id=1' → '/p/seeker_job-detail.html?id=1&s=…'（预览参数跟着走）
export function pageUrl(url) {
    const [path, query = ''] = String(url).split('?');
    const key = path.replace(/^\//, '').replace(/^pages\//, '').replace(/[\\/]/g, '_');
    const keep = new URLSearchParams();
    ['s', 'delay', 'nav', 'log', 'who'].forEach((name) => { if (params.has(name)) keep.set(name, params.get(name)); });
    return `/p/${key}.html?${query}${keep.toString() ? '&' + keep.toString() : ''}`;
}

let toastTimer = null;
function showToast(title, icon) {
    const box = document.getElementById('uni-toast');
    box.innerHTML = icon === 'success' || icon === 'error' ? `<div class="toast-ico">${icon === 'success' ? '✓' : '✕'}</div><div>${title}</div>` : `<div>${title}</div>`;
    box.className = 'uni-toast show' + (icon === 'success' || icon === 'error' ? ' uni-toast-ico' : '');
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => { box.className = 'uni-toast'; }, 1600);
}

function showModal(options) {
    const box = document.getElementById('uni-modal');
    const cancel = Boolean(options.showCancel !== false);
    box.innerHTML = `<div class="modal-card"><div class="modal-title">${options.title || '提示'}</div><div class="modal-body">${options.content || ''}</div>` +
        `<div class="modal-btns">${cancel ? '<div class="modal-btn" data-r="cancel">' + (options.cancelText || '取消') + '</div>' : ''}` +
        `<div class="modal-btn primary" data-r="confirm">${options.confirmText || '确定'}</div></div></div>`;
    box.className = 'uni-modal show';
    box.onclick = (event) => {
        const r = event.target.getAttribute('data-r');
        if (!r && event.target !== box) return;
        box.className = 'uni-modal';
        const confirmed = r === 'confirm';
        options.success && options.success({ confirm: confirmed, cancel: !confirmed });
        options.complete && options.complete({ confirm: confirmed, cancel: !confirmed });
    };
}

function showSheet(options, onPick) {
    const box = document.getElementById('picker-panel');
    box.innerHTML = '<div class="sheet">' + options.map((text, index) => `<div class="sheet-item" data-i="${index}">${text}</div>`).join('') + '<div class="sheet-item sheet-cancel">取消</div></div>';
    box.className = 'picker-panel show';
    box.onclick = (event) => {
        if (event.target === box) { box.className = 'picker-panel'; return; }
        if (event.target.classList.contains('sheet-cancel')) { box.className = 'picker-panel'; return; }
        const index = Number(event.target.getAttribute('data-i'));
        box.className = 'picker-panel';
        if (!isNaN(index)) onPick(index);
    };
}

function installUni(title, first, custom) {
    const go = (url, api) => {
        note(`uni.${api} ${url}`);
        if (!NAV) { showToast('跳转：' + url, 'none'); return; }
        location.href = pageUrl(url);
    };
    window.uni = {
        getStorageSync: (key) => (key in store ? store[key] : ''),
        setStorageSync: (key, value) => { store[key] = value; },
        removeStorageSync: (key) => { delete store[key]; },
        navigateTo: ({ url }) => go(url, 'navigateTo'),
        redirectTo: ({ url }) => go(url, 'redirectTo'),
        reLaunch: ({ url }) => go(url, 'reLaunch'),
        switchTab: ({ url }) => go(url, 'switchTab'),
        navigateBack: () => { note('uni.navigateBack'); if (NAV) history.length > 1 ? history.back() : (location.href = '/'); },
        showToast: ({ title, icon }) => { note(`toast: ${title}`); showToast(title, icon); },
        hideToast: () => { document.getElementById('uni-toast').className = 'uni-toast'; },
        showLoading: ({ title }) => showToast(title || '加载中', 'none'),
        hideLoading: () => { document.getElementById('uni-toast').className = 'uni-toast'; },
        showModal,
        pageScrollTo: ({ scrollTop }) => window.scrollTo({ top: scrollTop || 0, behavior: 'smooth' }),
        stopPullDownRefresh: () => {},
        startPullDownRefresh: () => {},
        vibrateShort: () => {},
        setClipboardData: ({ data, success, fail }) => {
            // 浏览器要求在用户手势里才能写剪贴板，这里只是预览，记一笔就行
            note('复制：' + data);
            success && success({ data });
        },
        getSystemInfoSync: () => ({ windowWidth: window.innerWidth, windowHeight: window.innerHeight, screenWidth: window.innerWidth, screenHeight: window.innerHeight, statusBarHeight: 20, platform: 'h5', pixelRatio: window.devicePixelRatio }),
        getWindowInfo: () => ({ windowWidth: window.innerWidth, windowHeight: window.innerHeight, statusBarHeight: 20, pixelRatio: window.devicePixelRatio }),
        getMenuButtonBoundingClientRect: () => ({ top: 6, bottom: 38, left: 300, right: 360, width: 60, height: 32 }),
        createSelectorQuery: () => ({ in() { return this; }, select() { return this; }, boundingClientRect() { return this; }, exec(cb) { cb && cb([null]); } }),
        createIntersectionObserver: () => ({ relativeToViewport() { return this; }, observe() {} }),
        onNetworkStatusChange: () => {},
        chooseFile: (options) => {
            const input = document.createElement('input');
            input.type = 'file';
            input.onchange = () => { if (input.files.length) options.success && options.success({ tempFilePaths: [input.files[0].name] }); };
            input.click();
        },
        chooseMessageFile: () => {}
    };
    const nav = document.getElementById('nav');
    nav.innerHTML = (first ? '<span class="nav-side"></span>' : '<span class="nav-back" title="返回">‹</span>') + `<span class="nav-title">${title}</span><span class="nav-side"></span>`;
    const back = nav.querySelector('.nav-back');
    if (back) back.onclick = () => { history.length > 1 ? history.back() : (location.href = '/'); };
    if (first) nav.classList.add('first');
    // navigationStyle 为 custom 的页面没有原生导航栏
    if (custom) {
        nav.remove();
        document.querySelector('main').classList.remove('uni-body');
    }
}

// picker 点一下弹出一列选项；日期 / 时间直接输入
function watchPickers() {
    document.addEventListener('click', (event) => {
        const picker = event.target.closest && event.target.closest('picker');
        if (!picker) return;
        const props = (picker.__vnode && picker.__vnode.props) || {};
        const onChange = props.onChange || (picker._vei && picker._vei.onChange && picker._vei.onChange.value);
        if (!onChange) return;
        if (props.mode === 'date' || props.mode === 'time') {
            const value = window.prompt(props.mode === 'date' ? '输入日期（YYYY-MM-DD）' : '输入时间（HH:mm）', props.mode === 'date' ? '2026-12-28' : '14:00');
            if (value) onChange({ detail: { value } });
            return;
        }
        showSheet(props.range || [], (index) => onChange({ detail: { value: index } }));
    });
}

// scroll-view 的 scroll-into-view：内容变化后滚到指定的那条
function watchScrollView() {
    new MutationObserver(() => {
        document.querySelectorAll('scroll-view').forEach((el) => {
            const anchor = el.getAttribute('scroll-into-view');
            if (!anchor || el.__anchor === anchor) return;
            el.__anchor = anchor;
            const target = el.querySelector('#' + (window.CSS && CSS.escape ? CSS.escape(anchor) : anchor));
            if (target) setTimeout(() => target.scrollIntoView({ block: 'end' }), 30);
        });
    }).observe(document.getElementById('app'), { childList: true, subtree: true, attributes: true, attributeFilter: ['scroll-into-view'] });
}

function drawLog() {
    const box = document.getElementById('log');
    const render = () => {
        if (!SHOW_LOG || !box) return;
        const lines = consoleLines.slice(-4).map((text) => `<div class="log-line">${text}</div>`)
            .concat(mock.apiLog.slice(-5).reverse().map((item) => `<div class="log-line ${item.ok ? '' : 'bad'}">${item.method} ${item.url.replace(/^\/(?:biz|user)\//, '')} · ${item.ms}ms${item.note ? ' · ' + item.note : ''}</div>`));
        box.innerHTML = lines.join('');
    };
    window.addEventListener('api-log', render);
    render();
}

export function boot(comp, { title, first, query, who, custom }) {
    mock.loginAs(params.get('who') || who);
    window.__mock = mock;
    installUni(title, first, custom);
    const app = Vue.createApp({
        ...comp,
        template: comp.template,
        created() {
            comp.onLoad && comp.onLoad.call(this, { ...(query || {}), ...(params.has('id') ? { id: params.get('id') } : {}) });
        },
        mounted() {
            this.$nextTick(() => { comp.onShow && comp.onShow.call(this); });
            watchPickers();
            watchScrollView();
            // 模拟页面的滚动钩子和触底钩子
            if (comp.onPageScroll) {
                window.addEventListener('scroll', () => comp.onPageScroll.call(this, { scrollTop: window.scrollY }), { passive: true });
            }
            if (comp.onReachBottom) {
                let firedAt = -1;
                window.addEventListener('scroll', () => {
                    if (window.scrollY + window.innerHeight < document.documentElement.scrollHeight - 80) return;
                    const at = document.documentElement.scrollHeight;
                    if (firedAt === at) return;
                    firedAt = at;
                    comp.onReachBottom.call(this);
                }, { passive: true });
            }
        },
        beforeUnmount() { comp.onUnload && comp.onUnload.call(this); }
    });
    app.config.compilerOptions.isCustomElement = (tag) => UNI_TAGS.has(tag);
    // 运行期的报错记到 window.__errs，截图前先看它，空白页多半是这里出的错
    window.__errs = [];
    window.addEventListener('error', (event) => window.__errs.push('error: ' + (event.message || event.error)));
    window.addEventListener('unhandledrejection', (event) => window.__errs.push('rejection: ' + (event.reason && event.reason.message || event.reason)));
    app.config.warnHandler = (message) => (window.__warns = window.__warns || []).push(message);
    app.config.errorHandler = (error) => {
        window.__errs.push('[Vue] ' + (error && error.stack || error));
        console.error('[Vue]', error);
    };
    app.mount('#app');
    drawLog();
    // 这个内置浏览器里 CSS 动画的时钟不走，进场动画会一直停在透明状态；每隔一会儿把动画快进到结束，截图才是最终样子
    setInterval(() => document.getAnimations().forEach((a) => { try { a.finish(); } catch (e) {} }), 400);
}
