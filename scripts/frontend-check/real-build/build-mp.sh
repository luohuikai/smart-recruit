#!/bin/bash
# 用 HBuilderX 自带的 uni-app 编译器把前端编译成微信小程序版本，检查小程序端能不能编译通过
#（和 HBuilderX 里“发行 → 小程序-微信”用的是同一套编译器）。它不能代替微信开发者工具里的真机预览，
# 但模板、样式、条件编译在这一步都是真的走了编译器的。源码先复制到系统临时目录，产物也输出到那里；
# 项目的 frontend 目录和 HBuilderX 安装目录都只读，不会留下任何文件。
# 用法：bash build-mp.sh
#       HBuilderX 不在默认位置时，先设环境变量 HBUILDERX_HOME 指向它的安装目录
D="$(cd "$(dirname "$0")" && pwd)"
F="$(cd "$D/../../../frontend" && pwd)"
H="${HBUILDERX_HOME:-}"
if [ -z "$H" ]; then
	# 默认是本机原来的安装位置；找不到就在各个盘的根目录下找 HBuilderX 开头的文件夹
	for cand in "D:/HBuilderX.5.24.2026081301/HBuilderX" /d/HBuilderX* /e/HBuilderX* /c/HBuilderX*; do
		if [ -f "$cand/plugins/uniapp-cli-vite/node_modules/@dcloudio/vite-plugin-uni/bin/uni.js" ]; then H="$cand"; break; fi
		if [ -f "$cand/HBuilderX/plugins/uniapp-cli-vite/node_modules/@dcloudio/vite-plugin-uni/bin/uni.js" ]; then H="$cand/HBuilderX"; break; fi
	done
fi
if [ -z "$H" ]; then
	echo "找不到 HBuilderX 自带的编译器。请把环境变量 HBUILDERX_HOME 设成 HBuilderX 的安装目录（里面有 plugins 文件夹）"
	exit 2
fi
# 中间产物放系统临时目录，和 paths.mjs 里的位置一致
U="$(cygpath -m "${TEMP:-/tmp}")/recruit-frontend-check/mp-build"

rm -rf "$U/project" "$U/dist"
mkdir -p "$U/project" "$U/dist"
cp -r "$F/App.vue" "$F/main.js" "$F/pages.json" "$F/manifest.json" "$F/uni.scss" "$F/pages" "$F/components" "$F/utils" "$F/static" "$U/project/"

# 环境变量照 HBuilderX 自己启动编译器时的那一套（见 plugins/uniapp-extension/out/index.js 里的 getEnv）
cd "$H/plugins/uniapp-cli-vite" || exit 1
UNI_INPUT_DIR="$U/project" \
UNI_OUTPUT_DIR="$U/dist" \
UNI_PLATFORM=mp-weixin \
NODE_ENV=production \
NODE_SKIP_PLATFORM_CHECK=1 \
NO_COLOR=1 \
UNI_HBUILDERX_PLUGINS="$H/plugins" \
UNI_HBUILDERX_LANGID=zh_CN \
HX_Version=5.24.2026081301 \
UNI_APPID=__UNI__RECRUIT \
UNI_CLOUD_SPACES='[ ]' \
"$H/plugins/node/node.exe" --no-warnings node_modules/@dcloudio/vite-plugin-uni/bin/uni.js build -p mp-weixin 2>&1 | tail -25
status=${PIPESTATUS[0]}
echo "build exit: $status"
[ "$status" -eq 0 ] && echo "产物目录：$U/dist"
exit "$status"
