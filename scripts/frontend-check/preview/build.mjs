// 浏览器预览工具：把 uni-app 页面转成能在浏览器里直接运行的静态页，可以点、可以输入。
// 页面的脚本和模板原样使用（只改写 import 路径），接口换成 src/mock.js 的假数据（来自 fixtures.json）。
// 生成的静态页放在系统临时目录里（见 paths.mjs），看完就可以删。用法：node build.mjs
import { createRequire } from 'node:module';
import { readFileSync, writeFileSync, mkdirSync, cpSync, rmSync } from 'node:fs';
import { join, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';
import { vueModules, frontend, workDir } from '../paths.mjs';

const modules = vueModules();
const require = createRequire(join(modules, 'x.js'));
const here = dirname(fileURLToPath(import.meta.url));
const site = join(workDir, 'preview-site');
const { parse } = require('@vue/compiler-sfc');

const pagesJson = JSON.parse(readFileSync(join(frontend, 'pages.json'), 'utf8'));
const appVue = parse(readFileSync(join(frontend, 'App.vue'), 'utf8')).descriptor;
const appStyle = appVue.styles.map((style) => style.content).join('\n');

// rpx → px：375 宽的屏幕上 1rpx = 0.5px（uni-app 运行时按屏幕宽度换算，这里取手机上的基准值）
const rpx2px = (css) => css.replace(/(-?\d*\.?\d+)rpx/g, (_, n) => `${Number(Number(n) * 0.5).toFixed(2).replace(/\.?0+$/, '')}px`);

// page 选择器对应页面根节点，预览里落到 body 上
const appCss = rpx2px(appStyle.replace(/(^|[}\s,])page\s*\{/gm, '$1body {'));

rmSync(site, { recursive: true, force: true });
mkdirSync(join(site, 'p'), { recursive: true });
writeFileSync(join(site, 'app.css'), appCss, 'utf8');
for (const name of ['base.css', 'harness.js', 'mock.js']) cpSync(join(here, 'src', name), join(site, name));
writeFileSync(join(site, 'fixtures.js'), 'export default ' + readFileSync(join(here, 'fixtures.json'), 'utf8') + ';\n', 'utf8');
cpSync(join(modules, 'vue', 'dist', 'vue.global.js'), join(site, 'vue.global.js'));
cpSync(join(frontend, 'utils', 'format.js'), join(site, 'format.js'));
cpSync(join(frontend, 'utils', 'ui.js'), join(site, 'ui.js'));
cpSync(join(frontend, 'utils', 'paging.js'), join(site, 'paging.js'));
mkdirSync(join(site, 'static'), { recursive: true });
cpSync(join(frontend, 'static', 'logo.png'), join(site, 'static', 'logo.png'));

const WHO = { seeker: 'seeker01', hr: 'hr01', admin: 'admin' };
const built = [];

for (const page of pagesJson.pages) {
    const relative = page.path + '.vue';
    const key = page.path.replace(/^pages\//, '').replace(/\//g, '_');
    const source = readFileSync(join(frontend, relative), 'utf8');
    const { descriptor, errors } = parse(source, { filename: relative });
    if (errors.length) throw new Error(relative + ': ' + errors.map((e) => e.message).join('; '));
    if (!descriptor.script || !descriptor.template) throw new Error(relative + ': 缺少 script 或 template');

    let script = descriptor.script.content;
    script = script.replace(/^[ \t]*import[ \t]*\{([^}]*)\}[ \t]*from[ \t]*'([^']+)';?[ \t]*$/gm, (line, names, from) => {
        const target = from.endsWith('format.js') ? '/format.js'
            : from.endsWith('ui.js') ? '/ui.js'
            : from.endsWith('paging.js') ? '/paging.js'
            : (from.endsWith('request.js') || from.endsWith('auth.js')) ? '/mock.js' : null;
        if (!target) throw new Error(relative + ': 预览工具没处理的 import ' + from);
        return `import {${names}} from '${target}';`;
    });
    // 改写之后只剩指向 /format.js、/ui.js、/paging.js、/mock.js 的单行 import；还有别的（比如多行 import）说明预览工具没覆盖到
    if (/^[ \t]*import[ \t](?!\{[^}]*\} from '\/(?:format|ui|paging|mock)\.js';[ \t]*$)/m.test(script)) throw new Error(relative + ': 有没处理掉的 import');
    if (!/export default\s*\{/.test(script)) throw new Error(relative + ': 找不到 export default {');
    // 智能助手是独立组件（components/assistant/assistant.vue，页面里写 <assistant /> 引用），预览只装页面本身：这一行去掉，免得浏览器报“解析不了组件”
    const template = descriptor.template.content.replace(/^[ \t]*(?:<!-- 智能助手[^\n]*-->\s*)?<assistant \/>[ \t]*\r?\n?/m, '');
    script = script.replace(/export default\s*\{/, 'const __component = {')
        + `\n__component.template = ${JSON.stringify(template)};\nexport default __component;\n`;
    writeFileSync(join(site, 'p', key + '.mjs'), script, 'utf8');

    const pageCss = rpx2px(descriptor.styles.map((style) => style.content).join('\n'));
    writeFileSync(join(site, 'p', key + '.css'), pageCss, 'utf8');

    const folder = page.path.split('/')[1];
    const who = WHO[folder] || 'seeker01';
    const title = (page.style && page.style.navigationBarTitleText) || '';
    const nav = (page.style && page.style.navigationStyle) || 'default';
    // 第一个页面（登录）之外都显示返回键；navigationStyle 为 custom 的页面不画导航栏
    const first = page === pagesJson.pages[0];
    const head = nav === 'custom' ? '<meta name="x-nav" content="none">' : '';
    writeFileSync(join(site, 'p', key + '.html'), `<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>${title}</title>
${head}
<link rel="stylesheet" href="/base.css">
<link rel="stylesheet" href="/app.css">
<link rel="stylesheet" href="/p/${key}.css">
<style id="page-style"></style>
</head>
<body class="${nav === 'custom' ? 'no-nav' : ''}">
<header class="uni-nav" id="nav"></header>
<main class="uni-body"><div id="app"></div></main>
<div id="uni-toast" class="uni-toast"></div>
<div id="uni-modal" class="uni-modal"></div>
<div id="picker-panel" class="picker-panel"></div>
<div id="log"></div>
<script src="/vue.global.js"></script>
<script type="module">
import comp from '/p/${key}.mjs';
import { boot } from '/harness.js';
boot(comp, { title: ${JSON.stringify(title)}, first: ${first}, who: ${JSON.stringify(who)}, custom: ${nav === 'custom'} });
</script>
</body>
</html>
`, 'utf8');
    built.push({ key, title, path: page.path, folder, who });
}

// 总览页：每个页面一个手机宽度的缩略窗口，点开是大图
const scenarioNames = { normal: '大模型结果', rule: '本地规则', old: '旧数据', empty: '空数据', error: '智能体报错' };
const cards = built.map((p) => `<div class="card" data-folder="${p.folder}">
<a class="open" href="/p/${p.key}.html" target="_blank" title="新窗口打开"><b>${p.title}</b><code>${p.path}</code></a>
<div class="frame-wrap"><iframe loading="lazy" src="/p/${p.key}.html?nav=0&log=0" scrolling="no"></iframe></div>
</div>`).join('\n');
writeFileSync(join(site, 'index.html'), `<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>页面总览</title>
<style>
body { margin: 0; font: 14px/1.5 -apple-system, 'Segoe UI', 'PingFang SC', 'Microsoft YaHei', sans-serif; background: #e9ecf3; color: #0f172a; }
.tools { position: sticky; top: 0; z-index: 5; display: flex; gap: 18px; align-items: center; padding: 10px 16px; background: #fff; border-bottom: 1px solid #e2e8f0; }
.tools label { display: flex; gap: 6px; align-items: center; }
.grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(300px, 1fr)); gap: 14px; padding: 14px; }
.card { background: #fff; border-radius: 12px; padding: 10px; box-shadow: 0 1px 3px rgba(15, 23, 42, 0.08); }
.open { display: flex; justify-content: space-between; align-items: baseline; gap: 8px; color: inherit; text-decoration: none; margin-bottom: 8px; }
.open code { font-size: 11px; color: #94a3b8; }
.frame-wrap { width: 100%; aspect-ratio: 375 / 780; overflow: hidden; border-radius: 10px; background: #f4f6fb; position: relative; }
iframe { position: absolute; top: 0; left: 0; width: 375px; height: 780px; border: 0; transform-origin: 0 0; background: #fff; }
body.plain .frame-wrap { display: none; }
</style>
</head>
<body>
<div class="tools">
<label>场景 <select id="s">${Object.entries(scenarioNames).map(([value, text]) => `<option value="${value}">${text}</option>`).join('')}</select></label>
<label>延迟 <select id="delay"><option value="">默认</option><option value="0">0</option><option value="4000">4 秒</option></select></label>
<label><input type="checkbox" id="plain"> 只看链接</label>
<span id="count"></span>
</div>
<div class="grid">
${cards}
</div>
<script>
const q = new URLSearchParams(location.search);
const s = document.getElementById('s'), d = document.getElementById('delay');
s.value = q.get('s') || 'normal'; d.value = q.get('delay') || '';
const apply = () => {
document.body.classList.toggle('plain', document.getElementById('plain').checked);
document.querySelectorAll('.card').forEach((card) => {
const frame = card.querySelector('iframe');
const w = card.querySelector('.frame-wrap').clientWidth;
frame.style.transform = 'scale(' + (w / 375) + ')';
const src = '/p/' + card.querySelector('.open').getAttribute('href').split('/p/')[1] + '?nav=0&log=0&s=' + s.value + (d.value ? '&delay=' + d.value : '');
if (frame.getAttribute('src') !== src) frame.setAttribute('src', src);
card.querySelector('.open').setAttribute('href', src.replace('&nav=0&log=0', ''));
});
q.set('s', s.value); history.replaceState(null, '', '?' + q.toString());
};
s.onchange = apply; d.onchange = apply; document.getElementById('plain').onchange = apply;
window.addEventListener('resize', apply);
apply();
</script>
</body>
</html>
`, 'utf8');

console.log(`已生成 ${built.length} 个页面 → ${site}`);
