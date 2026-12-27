// 编译检查：用 Vue 的 SFC 编译器把每个 .vue 文件过一遍——模板、脚本、样式各编译一次，有语法错误就报出来。
// 用法：node compile-check.mjs <a.vue> <b.vue> ...   （一般不直接调用，用 check.sh）
import { createRequire } from 'node:module';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { vueModules } from './paths.mjs';

const require = createRequire(join(vueModules(), 'x.js'));
const { parse, compileScript, compileTemplate, compileStyle } = require('@vue/compiler-sfc');
const files = process.argv.slice(2);
let bad = 0;
for (const file of files) {
    const name = file.replace(/^.*[\\/]frontend[\\/]/, '');
    const problems = [];
    try {
        const { descriptor, errors } = parse(readFileSync(file, 'utf8'), { filename: file });
        errors.forEach((e) => problems.push('parse: ' + (e.message || String(e))));
        if (descriptor.script || descriptor.scriptSetup) {
            try {
                compileScript(descriptor, { id: 'check' });
            } catch (e) {
                problems.push('script: ' + e.message);
            }
        }
        if (descriptor.template) {
            const result = compileTemplate({ source: descriptor.template.content, filename: file, id: 'check' });
            result.errors.forEach((e) => problems.push('template: ' + (e.message || String(e))));
        }
        // 样式也编译一遍：括号不配对、分号漏写这类错误在这里暴露；uni-app 的条件编译注释只是普通注释
        descriptor.styles.forEach((style, i) => {
            try {
                const result = compileStyle({ source: style.content, filename: file, id: 'data-v-check' });
                result.errors.forEach((e) => problems.push('style[' + i + ']: ' + (e.message || String(e))));
            } catch (e) {
                problems.push('style[' + i + ']: ' + e.message);
            }
        });
    } catch (e) {
        problems.push(e.message);
    }
    if (problems.length) {
        bad++;
        console.log('✗ ' + name);
        problems.forEach((p) => console.log('    ' + p));
    } else {
        console.log('✓ ' + name);
    }
}
console.log(bad ? `${bad} 个文件有问题` : `${files.length} 个文件全部通过`);
process.exit(bad ? 1 : 0);
