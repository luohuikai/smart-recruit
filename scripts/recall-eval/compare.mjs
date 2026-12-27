// 比较 recall-eval.mjs 的两次输出：token、耗时、推荐岗位的重合度、召回说明
// 用法：node scripts/recall-eval/compare.mjs baseline.json after.json jobs.json
import fs from 'node:fs';
const [a, b] = [process.argv[2], process.argv[3]].map((f) => JSON.parse(fs.readFileSync(f, 'utf8')));
const jobs = JSON.parse(fs.readFileSync(process.argv[4], 'utf8'));
const title = (id) => { const j = jobs[String(id)]; return j ? `${j.title}[${j.category || '-'}]` : `#${id}`; };
for (const key of Object.keys(a.profiles)) {
    const pa = a.profiles[key], pb = b.profiles[key];
    const run = (r) => `${r.items.length} 个 / ${r.ms} ms / 输入 ${r.aiMeta?.promptTokens ?? '-'} / 输出 ${r.aiMeta?.completionTokens ?? '-'}`;
    console.log(`\n== ${key} ==`);
    for (let i = 0; i < 2; i++) console.log(`  第 ${i + 1} 次  前: ${run(pa.runs[i])}\n           后: ${run(pb.runs[i])}`);
    for (let i = 0; i < 2; i++) {
        const ra = pa.runs[i], rb = pb.runs[i];
        const idsA = ra.items.map((it) => it.jobId), idsB = rb.items.map((it) => it.jobId);
        const overlap = idsB.filter((id) => idsA.includes(id)).length;
        const rec = rb.recall || {};
        console.log(`  第 ${i + 1} 次  重合 ${overlap}/${idsB.length}   召回: 方向 [${(rec.directions || []).join('、')}] 在招 ${rec.total} 候选 ${rec.pool} 选出 ${rec.recalled} 方式 ${rec.method}${rec.note ? '（' + rec.note + '）' : ''}`);
        console.log(`    前: ${idsA.map((id) => title(id) + ' ' + ra.items.find((it) => it.jobId === id).score).join(' | ')}`);
        console.log(`    后: ${idsB.map((id) => title(id) + ' ' + rb.items.find((it) => it.jobId === id).score).join(' | ')}`);
    }
}
const sum = (x, pick) => Object.values(x.profiles).flatMap((p) => p.runs).map(pick).reduce((s, v) => s + (v || 0), 0);
console.log(`\n合计 10 次调用  输入 token: ${sum(a, (r) => r.aiMeta?.promptTokens)} → ${sum(b, (r) => r.aiMeta?.promptTokens)}   输出 token: ${sum(a, (r) => r.aiMeta?.completionTokens)} → ${sum(b, (r) => r.aiMeta?.completionTokens)}   耗时(s): ${(sum(a, (r) => r.ms) / 1000).toFixed(1)} → ${(sum(b, (r) => r.ms) / 1000).toFixed(1)}`);
const second = (x) => Object.values(x.profiles).map((p) => p.runs[1].ms);
console.log(`第 2 次耗时(ms): 前 ${second(a).join(' / ')} → 后 ${second(b).join(' / ')}`);
