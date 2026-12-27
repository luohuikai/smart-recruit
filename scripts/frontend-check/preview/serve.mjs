// 给 build.mjs 生成的预览页起一个本地静态服务（浏览器不接受 file: 地址）。
// 用法：node serve.mjs [端口]   默认 4179；打开 http://127.0.0.1:4179/ 有页面清单
import { createServer } from 'node:http';
import { readFileSync, existsSync, statSync } from 'node:fs';
import { join, extname, normalize, sep } from 'node:path';
import { workDir } from '../paths.mjs';

const root = join(workDir, 'preview-site');
const port = Number(process.argv[2]) || 4179;
const types = {
    '.html': 'text/html; charset=utf-8',
    '.js': 'text/javascript; charset=utf-8',
    '.mjs': 'text/javascript; charset=utf-8',
    '.css': 'text/css; charset=utf-8',
    '.json': 'application/json; charset=utf-8',
    '.png': 'image/png',
    '.jpg': 'image/jpeg'
};

createServer((req, res) => {
    const url = decodeURIComponent(req.url.split('?')[0]);
    const file = url === '/' ? join(root, 'index.html') : normalize(join(root, url));
    if (!file.startsWith(root + sep) && file !== join(root, 'index.html')) {
        res.writeHead(403);
        res.end();
        return;
    }
    if (!existsSync(file) || !statSync(file).isFile()) {
        res.writeHead(404, { 'Content-Type': 'text/plain; charset=utf-8' });
        res.end('预览里没有这个文件：' + url);
        return;
    }
    res.writeHead(200, { 'Content-Type': types[extname(file)] || 'application/octet-stream', 'Cache-Control': 'no-store' });
    res.end(readFileSync(file));
}).listen(port, '127.0.0.1', () => {
    console.log('预览地址 http://127.0.0.1:' + port + '/  （Ctrl+C 停止）');
});
