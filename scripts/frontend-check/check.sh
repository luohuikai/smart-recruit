#!/bin/bash
# 前端改完后的两层快速检查（第三层是 real-build/build.sh 的真实构建）：
#   1. 编译：App.vue、27 个页面和 components 下的组件用 Vue 的编译器逐个编译（模板、脚本、样式），utils 下的文件用 Node 检查语法
#   2. 渲染：各种数据下页面上实际出现的文字，utils/paging.js 的分页逻辑，智能助手组件的显示和“点发送”之后的几步
# Vue 编译器直接用 HBuilderX 自带的那份，不需要 npm install。
# 用法：bash scripts/frontend-check/check.sh            两层都跑
#       bash scripts/frontend-check/check.sh a.vue b.vue 只编译指定的文件（相对 frontend 目录）
D="$(cd "$(dirname "$0")" && pwd)"
F="$(cd "$D/../../frontend" && pwd)"
all=0
if [ $# -eq 0 ]; then
	all=1
	set -- "$F/App.vue" "$F"/utils/*.js "$F"/pages/*/*.vue "$F"/components/*/*.vue
else
	files=()
	for f in "$@"; do files+=("$F/$f"); done
	set -- "${files[@]}"
fi
vue=()
js=()
for f in "$@"; do
	case "$f" in
		*.vue) vue+=("$f") ;;
		*.js) js+=("$f") ;;
	esac
done
status=0
if [ ${#js[@]} -gt 0 ]; then
	for f in "${js[@]}"; do
		if node --check "$f"; then echo "✓ ${f##*/project/}"; else echo "✗ ${f##*/project/}"; status=1; fi
	done
fi
if [ ${#vue[@]} -gt 0 ]; then
	node "$D/compile-check.mjs" "${vue[@]}" || status=1
fi
# 检查全部文件时接着跑渲染检查（通过的用例不逐条打印，只留汇总和有问题的）
if [ "$all" -eq 1 ]; then
	( cd "$D" && set -o pipefail && node render-check.mjs | grep -v "^✓" ) || status=1
fi
exit $status
