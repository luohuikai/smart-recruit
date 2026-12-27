# 岗位推荐召回的对照评估

推荐改成“先按技能方向和向量相似度召回 10 个，再交给大模型排序”前后，各量了一次：5 份不同方向的简历（前端、Java、测试、算法、混合），每份请求 2 次推荐。结论写在了 [系统设计说明 4.9](../../docs/系统设计说明.md)，这里的文件是当时的原始记录。

| 文件 | 是什么 |
| --- | --- |
| `recall-eval.mjs` | 评估脚本：注册 5 个临时求职者、上传简历、各请求 2 次推荐，把结果、token 和耗时写成 JSON，跑完删除临时账号 |
| `compare.mjs` | 比较两次输出：token、耗时、推荐岗位的重合度、召回说明 |
| `baseline.json` / `baseline.txt` | 改造前：全部在招岗位直接交给大模型，一次输入约 5 万 token |
| `after.json` / `after.txt` | 改造后：先召回 10 个，一次输入约 0.15 万 token |
| `jobs.json` | 岗位 id → 标题、类别，`compare.mjs` 用来把岗位 id 打印成标题 |

查看当时的对比（只读，不调用任何接口）：

```bash
node scripts/recall-eval/compare.mjs scripts/recall-eval/baseline.json scripts/recall-eval/after.json scripts/recall-eval/jobs.json
```

以后再改推荐召回时重新量一次：

```bash
node scripts/dev-stack.mjs up --wait                      # 先启动后端
node scripts/recall-eval/recall-eval.mjs 新的结果.json     # 10 次推荐调用，消耗大模型额度
```
