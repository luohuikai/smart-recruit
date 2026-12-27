// 给 build.sh 构建出来的 H5 版本起一个本地静态服务。
// 接口请求由页面直接发到网关（utils/config.js 里的 BASE_URL），这里不代理；所以要先启动后端。
// 用法：node serve-dist.mjs [端口]   默认 4180
import { createServer } from 'node:http';
import { readFileSync, existsSync, statSync } from 'node:fs';
import { join, extname, normalize, sep } from 'node:path';
import { workDir } from '../paths.mjs';

const root = join(workDir, 'h5-build', 'dist');
const port = Number(process.argv[2]) || 4180;
const types = {
    '.html': 'text/html; charset=utf-8',
    '.js': 'text/javascript; charset=utf-8',
    '.css': 'text/css; charset=utf-8',
    '.json': 'application/json; charset=utf-8',
    '.png': 'image/png',
    '.jpg': 'image/jpeg',
    '.svg': 'image/svg+xml',
    '.woff2': 'font/woff2',
    '.ttf': 'font/ttf'
};

createServer((req, res) => {
    const url = decodeURIComponent(req.url.split('?')[0]);
    let file = url === '/' ? join(root, 'index.html') : normalize(join(root, url));
    if (!file.startsWith(root + sep)) {
        res.writeHead(403);
        res.end();
        return;
    }
    // 没有扩展名又找不到文件的路径按单页应用处理，回首页
    if (!existsSync(file) && !extname(url)) file = join(root, 'index.html');
    if (!existsSync(file) || !statSync(file).isFile()) {
        res.writeHead(404, { 'Content-Type': 'text/plain; charset=utf-8' });
        res.end('没有这个文件：' + url);
        return;
    }
    res.writeHead(200, { 'Content-Type': types[extname(file)] || 'application/octet-stream', 'Cache-Control': 'no-store' });
    res.end(readFileSync(file));
}).listen(port, '127.0.0.1', () => {
    console.log('H5 版本 http://127.0.0.1:' + port + '/  （Ctrl+C 停止）');
});
