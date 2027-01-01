# 前端校验工具

前端没有引入测试框架，改完页面后用这里的脚本检查。它们都直接用 HBuilderX 自带的 Vue / uni-app 编译器（版本和“运行到浏览器”的一致），**不需要 npm install**；只要求本机装了 Node.js 和 HBuilderX。

| 脚本 | 做什么 | 什么时候用 |
| --- | --- | --- |
| `check.sh` | ① 编译检查：`App.vue`、27 个页面和 `components/` 下的组件用 Vue 的编译器逐个编译（模板、脚本、样式），`utils/*.js` 检查语法；② 渲染检查：把页面的脚本和模板用 Vue 的服务端渲染跑一遍，核对各种数据下页面上实际出现的文字（大模型结果 / 本地规则结果 / 加载中 / 失败 / 筛选后没有结果……），以及智能助手弹窗的各种样子（例句、来源标签、等回答、历史列表）和“23 个页面都接了悬浮入口”；③ 分页逻辑用例（`utils/paging.js` 的取一页、静默刷新、过期响应丢弃）；④ 流程用例：不渲染，用和页面一样的 vm 直接调用页面的方法，核对几步之间状态怎么变（文字面试和智能助手“点发送”之后的全过程、首页筛选小窗、面试复核、管理员的“测试连接”） | 每次改完前端都跑，几秒钟 |
| `preview/build.mjs` + `serve.mjs` | 浏览器预览：把页面转成静态页，接口换成假数据（`fixtures.json`），不用启动后端就能点、能输入 | 想快速看某个状态下的页面（`?s=rule`、`?s=error` 等） |
| `real-build/build.sh` + `serve-dist.mjs` | 真实构建：用 HBuilderX 自带的 uni-app 编译器构建出 H5 版本，和 HBuilderX 里用的是同一套编译器；页面直接请求本机网关 | 大的改动之后，对着真实后端在浏览器里看一遍 |
| `real-build/build-mp.sh` | 用同一套编译器把前端编译成微信小程序版本，检查模板、样式、条件编译在小程序端能不能过 | 改了和平台有关的代码（条件编译、平台专属样式）之后 |

## 用法

```bash
# 1. 编译 + 渲染检查（全部通过时只输出两行汇总）
bash scripts/frontend-check/check.sh
bash scripts/frontend-check/check.sh pages/seeker/home.vue utils/paging.js   # 只检查指定的文件

# 2. 浏览器预览（假数据）
node scripts/frontend-check/preview/build.mjs          # 生成静态页
node scripts/frontend-check/preview/serve.mjs         # http://127.0.0.1:4179/ 有页面清单
node scripts/frontend-check/preview/dump-fixtures.mjs # 演示数据变了、要刷新假数据时才需要（读本地 MySQL）

# 3. 真实构建（先启动后端）
bash scripts/frontend-check/real-build/build.sh
node scripts/frontend-check/real-build/serve-dist.mjs # http://127.0.0.1:4180/

# 4. 微信小程序版本试编译（不需要启动后端，也不需要微信开发者工具）
bash scripts/frontend-check/real-build/build-mp.sh
```

说明：

- 预览页和构建产物都放在系统临时目录（`%TEMP%\recruit-frontend-check`），不进项目，随时可以删。
- `frontend/` 目录和 HBuilderX 安装目录都只读，脚本不会往里写任何文件。
- HBuilderX 装在别的位置时，设环境变量 `HBUILDERX_HOME` 指向它的安装目录（里面有 `plugins` 文件夹）。
- 预览页地址里的参数：`/p/<目录>_<页面>.html?s=normal|rule|old|empty|error` 切换接口返回的情形，`&delay=毫秒` 模拟慢接口；页面实例要用 `document.querySelector('#app').__vue_app__._instance.proxy` 拿，生命周期钩子用 `vm.$options.onShow.call(vm)` 触发。
- 预览只装页面本身：页面里的 `<assistant />`（智能助手，`frontend/components/assistant/assistant.vue`）会被去掉，所以预览页右下角没有那个悬浮按钮；要看它得用真实构建。
- 渲染检查只核对文字和结构，看不到样式和平台差异；真机和 HBuilderX 内置浏览器里的效果仍然要在 HBuilderX 里点一遍。
- 渲染用例看的是某一刻的页面，发现不了“几步之间状态变了”这类问题。给页面加多步交互时，在 `render-check.mjs` 末尾的流程用例里加一段：用 `pageVm()` 拿一个和页面一样的 vm，直接调它的方法，每一步用 `flowCheck()` 核对状态。请求函数默认永不返回，想让它按自己的意思返回，把实现放进 `globalThis.__stub`；计时器要自己走一步（`fire()`）。
- 渲染检查默认把本地存储里的 token 当成有值（登录后的状态）；要渲染“没登录”的样子，在用例里写 `storage: { token: '' }`。
