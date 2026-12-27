// 这几个脚本共用的路径：前端目录、HBuilderX 自带的 Vue 编译器。
// Vue 的版本和 HBuilderX 里“运行到浏览器”用的是同一份，所以不需要另外 npm install，
// 也不会因为依赖目录被清理而失效。换了一台机器或 HBuilderX 升级后换了目录时，设环境变量 HBUILDERX_HOME 指向 HBuilderX 的安装目录。
import { existsSync, readdirSync } from 'node:fs';
import { join, dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
export const projectRoot = resolve(here, '..', '..');
export const frontend = join(projectRoot, 'frontend');
// 中间产物（预览页面、H5 构建结果）都是用完即弃的，放到系统临时目录，不放进项目
export const workDir = join(process.env.TEMP || process.env.TMP || '.', 'recruit-frontend-check');

const COMPILER = ['plugins', 'uniapp-cli-vite', 'node_modules', 'vue', 'package.json'];

function isHbxHome(dir) {
    // 兼容两种目录层级：HBuilderX/plugins/… 和 HBuilderX/HBuilderX/plugins/…
    return existsSync(join(dir, ...COMPILER)) || existsSync(join(dir, 'HBuilderX', ...COMPILER));
}

/** 找 HBuilderX 的安装目录：先看环境变量，再按本机原来的位置，最后在各个盘的根目录下找 HBuilderX 开头的文件夹 */
export function findHbxHome() {
    const candidates = [process.env.HBUILDERX_HOME, 'D:/HBuilderX.5.24.2026081301/HBuilderX'].filter(Boolean);
    for (const root of ['D:/', 'E:/', 'C:/']) {
        let names = [];
        try { names = readdirSync(root); } catch (e) { /* 这个盘不存在就跳过 */ }
        names.filter((name) => /^hbuilderx/i.test(name)).forEach((name) => candidates.push(join(root, name)));
    }
    return candidates.find(isHbxHome) || null;
}

/** HBuilderX 自带的 node_modules（里面有 vue、@vue/compiler-sfc）；找不到就直接报错退出，并说明怎么处理 */
export function vueModules() {
    const home = findHbxHome();
    if (!home) {
        console.error('找不到 HBuilderX 自带的 Vue 编译器。请安装 HBuilderX，或者把环境变量 HBUILDERX_HOME 设成它的安装目录（里面有 plugins 文件夹）。');
        process.exit(2);
    }
    return existsSync(join(home, ...COMPILER)) ? join(home, ...COMPILER.slice(0, -2)) : join(home, 'HBuilderX', ...COMPILER.slice(0, -2));
}
