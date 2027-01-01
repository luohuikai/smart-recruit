<script>
	export default {
		onLaunch: function() {
			console.log('App Launch')
		},
		onShow: function() {
			console.log('App Show')
		},
		onHide: function() {
			console.log('App Hide')
		}
	}
</script>

<style>
	/* ============================================================
	   设计系统 Design Tokens
	   全项目只用 px；颜色、圆角、阴影都从这里取，页面里不另起一套
	   ============================================================ */
	page {
		--brand: #4f46e5;
		--brand-2: #7c3aed;
		--brand-3: #a855f7;
		--brand-gradient: linear-gradient(135deg, #4f46e5 0%, #7c3aed 55%, #9333ea 100%);
		--brand-soft: #eef2ff;
		--brand-soft-2: #e0e7ff;
		--brand-line: #c7d2fe;
		--ink: #0f172a;
		--ink-2: #334155;
		--ink-3: #64748b;
		--muted: #94a3b8;
		--line: #e2e8f0;
		--bg: #f4f6fb;
		--card: #ffffff;
		--fill: #f8fafc;
		--green: #10b981;
		--amber: #f59e0b;
		--red: #ef4444;
		--cyan: #06b6d4;
		--orange: #f97316;
		--green-soft: #ecfdf5;
		--amber-soft: #fffbeb;
		--red-soft: #fef2f2;
		--cyan-soft: #ecfeff;
		--purple-soft: #f5f3ff;
		--radius: 16px;
		--radius-sm: 10px;
		--radius-lg: 22px;
		--shadow-sm: 0 1px 2px rgba(15, 23, 42, 0.04), 0 2px 8px rgba(15, 23, 42, 0.04);
		--shadow-md: 0 10px 30px -12px rgba(15, 23, 42, 0.16);
		--shadow-lg: 0 20px 50px -20px rgba(79, 70, 229, 0.35);
		--ease: cubic-bezier(0.22, 0.61, 0.36, 1);
		background-color: var(--bg);
		color: var(--ink);
		font-size: 14px;
		line-height: 1.6;
		font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', 'PingFang SC', 'Hiragino Sans GB', 'Microsoft YaHei', 'Helvetica Neue', Arial, sans-serif;
		-webkit-font-smoothing: antialiased;
	}

	/* #ifdef H5 */
	uni-page-wrapper {
		background: #f4f6fb;
	}

	/* H5 的输入框占位文字是 uni-app 自带的灰色，这里统一成设计系统里的浅灰 */
	.uni-input-placeholder {
		color: #a3abbd !important;
	}
	/* #endif */

	/* ============================================================
	   布局工具类
	   ============================================================ */
	.page {
		max-width: 1200px;
		margin: 0 auto;
		padding: 16px 16px 110px;
		box-sizing: border-box;
		animation: pageIn 0.35s ease backwards;
	}

	.page-narrow {
		max-width: 760px;
	}

	/* 列表页顶部的筛选区：吸顶，滚动时一直能看到 */
	.sticky-bar {
		position: sticky;
		top: var(--window-top);
		z-index: 10;
		background: var(--bg);
		padding-top: 8px;
	}

	.row {
		display: flex;
		align-items: center;
	}

	.between {
		justify-content: space-between;
	}

	.center {
		justify-content: center;
	}

	/* 两端对齐：每行贴左排，和 flex 的 gap 一起用 */
	.left {
		justify-content: flex-start;
	}

	.wrap {
		flex-wrap: wrap;
	}

	.col {
		display: flex;
		flex-direction: column;
	}

	.flex1 {
		flex: 1;
		min-width: 0;
	}

	.gap-sm {
		gap: 6px;
	}

	.gap-md {
		gap: 10px;
	}

	.gap-lg {
		gap: 14px;
	}

	.mt-sm {
		margin-top: 8px;
	}

	.mt-md {
		margin-top: 12px;
	}

	.mt-lg {
		margin-top: 16px;
	}

	@keyframes pageIn {
		from {
			opacity: 0;
			transform: translateY(8px);
		}

		to {
			opacity: 1;
			transform: none;
		}
	}

	/* 切换标签、展开内容时的进场动画 */
	@keyframes slideUp {
		from {
			opacity: 0;
			transform: translateY(10px);
		}

		to {
			opacity: 1;
			transform: none;
		}
	}

	@keyframes fadeIn {
		from {
			opacity: 0;
		}

		to {
			opacity: 1;
		}
	}

	/* 图表的条从 0 长出来：横向的用 growX（配 transform-origin: left），纵向的用 growY（配 bottom） */
	@keyframes growX {
		from {
			transform: scaleX(0);
		}

		to {
			transform: scaleX(1);
		}
	}

	@keyframes growY {
		from {
			transform: scaleY(0);
		}

		to {
			transform: scaleY(1);
		}
	}

	.anim-in {
		animation: slideUp 0.3s var(--ease) backwards;
	}

	/* 列表逐条进场 */
	.stagger > .card:nth-child(1) {
		animation-delay: 0s;
	}

	.stagger > .card:nth-child(2) {
		animation-delay: 0.04s;
	}

	.stagger > .card:nth-child(3) {
		animation-delay: 0.08s;
	}

	.stagger > .card:nth-child(4) {
		animation-delay: 0.12s;
	}

	.stagger > .card:nth-child(5) {
		animation-delay: 0.16s;
	}

	.stagger > .card:nth-child(6) {
		animation-delay: 0.2s;
	}

	.stagger > .card {
		animation: slideUp 0.35s var(--ease) backwards;
	}

	/* ============================================================
	   文字
	   ============================================================ */
	.muted {
		color: var(--muted);
		font-size: 12.5px;
	}

	.hello {
		font-size: 20px;
		font-weight: 800;
		margin-bottom: 4px;
		letter-spacing: 0.2px;
	}

	.title-lg {
		font-size: 22px;
		font-weight: 800;
		line-height: 1.35;
	}

	.title-md {
		font-size: 16.5px;
		font-weight: 700;
		line-height: 1.4;
	}

	.title-sm {
		font-size: 15px;
		font-weight: 600;
		line-height: 1.4;
	}

	.desc {
		font-size: 13px;
		color: var(--ink-2);
		line-height: 1.7;
	}

	.tiny {
		font-size: 11.5px;
		color: var(--muted);
	}

	/* 数字用等宽字形，滚动时不会抖 */
	.num {
		font-variant-numeric: tabular-nums;
		font-weight: 800;
	}

	.divider {
		height: 1px;
		background: #eef1f6;
		margin: 14px 0;
	}

	.pre-wrap {
		white-space: pre-wrap;
		word-break: break-all;
	}

	.ellipsis {
		overflow: hidden;
		white-space: nowrap;
		text-overflow: ellipsis;
	}

	.clamp-2 {
		display: -webkit-box;
		-webkit-box-orient: vertical;
		-webkit-line-clamp: 2;
		overflow: hidden;
	}

	/* 长段落先露出一部分，点“查看全部”再展开 */
	.clamp-6 {
		display: -webkit-box;
		-webkit-box-orient: vertical;
		-webkit-line-clamp: 6;
		overflow: hidden;
	}

	.link {
		color: var(--brand);
		cursor: pointer;
		font-weight: 600;
	}

	.link:active {
		opacity: 0.6;
	}

	/* ============================================================
	   区块标题：左侧一条渐变竖条，右侧可以放“查看全部”
	   ============================================================ */
	.section-title {
		display: flex;
		align-items: center;
		font-size: 16px;
		font-weight: 700;
		color: var(--ink);
		margin-bottom: 12px;
		letter-spacing: 0.2px;
		line-height: 1.4;
	}

	.sec-bar {
		display: inline-block;
		width: 4px;
		height: 15px;
		border-radius: 2px;
		background: var(--brand-gradient);
		margin-right: 8px;
		flex-shrink: 0;
	}

	.sec-more {
		margin-left: auto;
		display: flex;
		align-items: center;
		font-size: 12.5px;
		font-weight: 500;
		color: var(--brand);
		cursor: pointer;
	}

	.sec-more:active {
		opacity: 0.6;
	}

	/* 卡片里的标题行：标题 + 右侧操作 */
	.card-head {
		display: flex;
		align-items: center;
		justify-content: space-between;
		margin-bottom: 12px;
	}

	.card-head .section-title {
		margin-bottom: 0;
	}

	/* ============================================================
	   卡片
	   ============================================================ */
	.card {
		background: var(--card);
		border: 1px solid rgba(15, 23, 42, 0.05);
		border-radius: var(--radius);
		padding: 18px;
		margin-bottom: 14px;
		box-shadow: var(--shadow-sm);
		transition: transform 0.25s var(--ease), box-shadow 0.25s var(--ease), border-color 0.25s var(--ease);
	}

	.card-sm {
		padding: 14px;
	}

	.card-tint {
		background: linear-gradient(135deg, #f8f9ff 0%, #f5f3ff 100%);
		border-color: #e4e6fb;
	}

	.card-flat {
		box-shadow: none;
	}

	@media (hover: hover) {
		.card:hover {
			box-shadow: var(--shadow-md);
		}

		.card-click {
			cursor: pointer;
		}

		.card-click:hover {
			transform: translateY(-3px);
			box-shadow: var(--shadow-md);
			border-color: rgba(79, 70, 229, 0.22);
		}
	}

	.card-click:active {
		transform: scale(0.985);
	}

	/* ============================================================
	   按钮
	   uni-app 的 button[disabled] 自带一套灰底，选择器权重更高，这里用 .btn.btn[disabled] 才盖得住
	   ============================================================ */
	.btn {
		background: var(--brand-gradient);
		color: #fff;
		border-radius: 12px;
		padding: 11px 22px;
		text-align: center;
		font-size: 14px;
		font-weight: 600;
		line-height: 1.2;
		letter-spacing: 0.3px;
		border: none;
		margin: 0;
		box-shadow: 0 8px 20px -8px rgba(79, 70, 229, 0.55);
		transition: transform 0.18s var(--ease), box-shadow 0.18s var(--ease), opacity 0.18s var(--ease), background 0.18s var(--ease), color 0.18s var(--ease);
		cursor: pointer;
	}

	.btn::after {
		border: none;
	}

	@media (hover: hover) {
		.btn:hover {
			transform: translateY(-1px);
			box-shadow: 0 12px 26px -8px rgba(79, 70, 229, 0.65);
		}
	}

	.btn:active {
		transform: scale(0.97);
	}

	.btn.btn[disabled] {
		background: #c7d2fe;
		color: #fff;
		box-shadow: none;
	}

	.btn-plain {
		background: #fff;
		color: var(--brand);
		border: 1px solid var(--brand-line);
		box-shadow: none;
	}

	@media (hover: hover) {
		.btn-plain:hover {
			background: var(--brand-soft);
			box-shadow: none;
		}
	}

	.btn-danger {
		background: linear-gradient(135deg, #ef4444, #f97316);
		box-shadow: 0 8px 20px -8px rgba(239, 68, 68, 0.5);
	}

	.btn-gray {
		background: #eef1f6;
		color: #475569;
		box-shadow: none;
	}

	@media (hover: hover) {
		.btn-gray:hover {
			background: #e2e8f0;
			box-shadow: none;
		}
	}

	/* 幽灵按钮：只要文字和描边，用在次要操作上 */
	.btn-ghost {
		background: transparent;
		color: var(--ink-3);
		border: 1px solid var(--line);
		box-shadow: none;
	}

	@media (hover: hover) {
		.btn-ghost:hover {
			background: #fff;
			color: var(--brand);
			border-color: var(--brand-line);
			box-shadow: none;
		}
	}

	.btn-small {
		display: inline-block;
		padding: 6px 15px;
		font-size: 12.5px;
		border-radius: 999px;
		line-height: 1.5;
	}

	.btn-mini {
		display: inline-block;
		padding: 3px 11px;
		font-size: 11.5px;
		border-radius: 999px;
		line-height: 1.5;
	}

	.btn-ico {
		margin-right: 4px;
	}

	/* ============================================================
	   表单
	   ============================================================ */
	.field {
		margin-bottom: 14px;
	}

	.label {
		font-size: 12.5px;
		color: var(--ink-3);
		font-weight: 600;
		margin-bottom: 6px;
		display: flex;
		align-items: center;
		letter-spacing: 0.2px;
	}

	/* 必填项：名字前面的红星 */
	.req::before {
		content: '*';
		color: var(--red);
		margin-right: 3px;
	}

	.input {
		background: var(--fill);
		border: 1px solid var(--line);
		border-radius: 12px;
		padding: 0 14px;
		height: 44px;
		font-size: 14px;
		color: var(--ink);
		width: 100%;
		box-sizing: border-box;
		transition: border-color 0.2s var(--ease), box-shadow 0.2s var(--ease), background 0.2s var(--ease);
	}

	.input:focus-within,
	.input:focus {
		border-color: #818cf8;
		background: #fff;
		box-shadow: 0 0 0 4px rgba(99, 102, 241, 0.14);
	}

	.textarea {
		background: var(--fill);
		border: 1px solid var(--line);
		border-radius: 12px;
		padding: 12px 14px;
		font-size: 14px;
		width: 100%;
		height: 120px;
		box-sizing: border-box;
		margin-bottom: 14px;
		transition: border-color 0.2s var(--ease), box-shadow 0.2s var(--ease), background 0.2s var(--ease);
	}

	.textarea:focus-within,
	.textarea:focus {
		border-color: #818cf8;
		background: #fff;
		box-shadow: 0 0 0 4px rgba(99, 102, 241, 0.14);
	}

	/* 带边框的输入框里放图标或按钮（如密码框的“显示”） */
	.input-box {
		display: flex;
		align-items: center;
		background: var(--fill);
		border: 1px solid var(--line);
		border-radius: 12px;
		padding: 0 14px;
		height: 44px;
		width: 100%;
		box-sizing: border-box;
		transition: border-color 0.2s var(--ease), box-shadow 0.2s var(--ease), background 0.2s var(--ease);
	}

	.input-box:focus-within {
		border-color: #818cf8;
		background: #fff;
		box-shadow: 0 0 0 4px rgba(99, 102, 241, 0.14);
	}

	.input-box-ico {
		color: var(--muted);
		font-size: 15px;
		margin-right: 10px;
		flex-shrink: 0;
	}

	.input-box-input {
		flex: 1;
		min-width: 0;
		height: 100%;
		font-size: 14px;
		color: var(--ink);
	}

	.input-box-act {
		color: var(--muted);
		font-size: 13px;
		padding: 6px 0 6px 10px;
		cursor: pointer;
		flex-shrink: 0;
	}

	.picker {
		display: flex;
		align-items: center;
		justify-content: space-between;
		color: var(--ink);
	}

	.picker-caret {
		color: var(--muted);
		font-size: 12px;
		margin-left: 8px;
		flex-shrink: 0;
	}

	.hint {
		font-size: 12px;
		color: var(--muted);
		line-height: 1.6;
		margin: -4px 0 12px;
	}

	/* 两列并排的表单：窄屏自动变一列 */
	.form-grid {
		display: grid;
		grid-template-columns: 1fr;
		gap: 0 12px;
	}

	@media (min-width: 720px) {
		.form-grid {
			grid-template-columns: 1fr 1fr;
		}
	}

	/* 二选一 / 多选一的按钮组 */
	.opt-group {
		display: flex;
		flex-wrap: wrap;
		gap: 8px;
	}

	.opt-btn {
		padding: 8px 16px;
		border-radius: 999px;
		border: 1px solid var(--line);
		background: #fff;
		color: var(--ink-2);
		font-size: 13px;
		cursor: pointer;
		transition: all 0.18s var(--ease);
	}

	.opt-btn.active {
		background: var(--brand-soft);
		border-color: var(--brand);
		color: var(--brand);
		font-weight: 600;
	}

	.opt-btn:active {
		transform: scale(0.96);
	}

	/* 表单里的一段附属输入 */
	.sub-form {
		margin-top: 12px;
		background: var(--fill);
		border: 1px solid var(--line);
		padding: 14px;
		border-radius: 12px;
	}

	.sub-label {
		font-size: 13px;
		color: var(--ink-2);
		font-weight: 600;
		margin: 12px 0 6px;
	}

	/* ============================================================
	   标签 / 筛选片
	   ============================================================ */
	.tag {
		display: inline-flex;
		align-items: center;
		background: var(--brand-soft);
		color: var(--brand);
		padding: 2px 10px;
		border-radius: 999px;
		font-size: 11.5px;
		font-weight: 500;
		line-height: 1.7;
		margin-right: 6px;
		margin-bottom: 6px;
		white-space: nowrap;
	}

	/* 带圆点的状态标签：颜色跟随文字 */
	.tag-dot::before {
		content: '';
		width: 5px;
		height: 5px;
		border-radius: 50%;
		background: currentColor;
		margin-right: 5px;
		flex-shrink: 0;
	}

	.tag-green {
		background: #ecfdf5;
		color: #059669;
	}

	.tag-orange {
		background: #fffbeb;
		color: #d97706;
	}

	.tag-red {
		background: #fef2f2;
		color: #dc2626;
	}

	.tag-gray {
		background: #f1f5f9;
		color: #64748b;
	}

	.tag-purple {
		background: #f5f3ff;
		color: #7c3aed;
	}

	.tag-cyan {
		background: #ecfeff;
		color: #0891b2;
	}

	/* 实心的小标签：卡片角标用 */
	.solid-tag {
		display: inline-block;
		padding: 1px 8px;
		border-radius: 6px;
		background: var(--green);
		color: #fff;
		font-size: 10.5px;
		font-weight: 700;
		line-height: 1.6;
		white-space: nowrap;
	}

	.solid-tag-rule {
		background: #94a3b8;
	}

	.solid-tag-gray {
		background: #cbd5e1;
	}

	/* 筛选片：一行排开，选中反色 */
	.chips {
		display: flex;
		flex-wrap: wrap;
		gap: 8px;
	}

	.chip {
		padding: 6px 14px;
		border-radius: 999px;
		background: #fff;
		border: 1px solid var(--line);
		font-size: 12.5px;
		color: var(--ink-2);
		cursor: pointer;
		transition: all 0.18s var(--ease);
	}

	.chip.active {
		background: var(--ink);
		color: #fff;
		border-color: var(--ink);
		font-weight: 600;
	}

	.chip:active {
		transform: scale(0.96);
	}

	/* ============================================================
	   Tabs（分段控件）
	   ============================================================ */
	.tabs {
		display: flex;
		gap: 4px;
		background: #fff;
		border: 1px solid rgba(15, 23, 42, 0.05);
		border-radius: 14px;
		padding: 4px;
		margin-bottom: 14px;
		box-shadow: var(--shadow-sm);
	}

	.tab {
		flex: 1;
		display: flex;
		align-items: center;
		justify-content: center;
		text-align: center;
		padding: 9px 4px;
		border-radius: 10px;
		font-size: 13.5px;
		color: var(--ink-3);
		font-weight: 500;
		transition: all 0.2s var(--ease);
		cursor: pointer;
		white-space: nowrap;
	}

	.tab.active {
		background: var(--brand-gradient);
		color: #fff;
		font-weight: 600;
		box-shadow: 0 6px 16px -6px rgba(79, 70, 229, 0.55);
	}

	.tab-count {
		display: inline-block;
		min-width: 18px;
		padding: 0 5px;
		margin-left: 4px;
		border-radius: 9px;
		font-size: 10.5px;
		font-weight: 600;
		line-height: 16px;
		background: rgba(79, 70, 229, 0.1);
		color: var(--brand);
	}

	.tab.active .tab-count {
		background: rgba(255, 255, 255, 0.26);
		color: #fff;
	}

	/* ============================================================
	   搜索框
	   ============================================================ */
	.search-box {
		display: flex;
		align-items: center;
		gap: 8px;
		background: #fff;
		border: 1px solid rgba(15, 23, 42, 0.06);
		border-radius: 14px;
		padding: 6px 6px 6px 14px;
		margin-bottom: 14px;
		box-shadow: var(--shadow-sm);
		transition: box-shadow 0.2s var(--ease), border-color 0.2s var(--ease);
	}

	.search-box:focus-within {
		border-color: #a5b4fc;
		box-shadow: 0 0 0 4px rgba(99, 102, 241, 0.12);
	}

	.search-ico {
		font-size: 15px;
		opacity: 0.6;
	}

	.search-input {
		flex: 1;
		min-width: 0;
		height: 34px;
		font-size: 13.5px;
	}

	.search-btn {
		flex-shrink: 0;
	}

	/* ============================================================
	   Hero 横幅
	   ============================================================ */
	.hero-banner {
		position: relative;
		overflow: hidden;
		border-radius: var(--radius-lg);
		padding: 22px 20px 18px;
		margin-bottom: 16px;
		color: #fff;
		background: linear-gradient(120deg, #1e1b4b 0%, #4338ca 45%, #7c3aed 100%);
		box-shadow: 0 20px 45px -20px rgba(67, 56, 202, 0.6);
	}

	.hero-banner::before {
		content: '';
		position: absolute;
		width: 280px;
		height: 280px;
		right: -80px;
		top: -120px;
		border-radius: 50%;
		background: radial-gradient(circle, rgba(168, 85, 247, 0.55) 0%, rgba(168, 85, 247, 0) 70%);
		pointer-events: none;
	}

	.hero-banner::after {
		content: '';
		position: absolute;
		width: 240px;
		height: 240px;
		left: 30%;
		bottom: -150px;
		border-radius: 50%;
		background: radial-gradient(circle, rgba(56, 189, 248, 0.3) 0%, rgba(56, 189, 248, 0) 70%);
		pointer-events: none;
	}

	.hero-inner {
		position: relative;
		z-index: 1;
	}

	/* 横幅最上面一条：左边是身份，右边是消息和退出 */
	.hero-bar {
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: 8px;
		margin-bottom: 14px;
	}

	.hero-role {
		font-size: 11.5px;
		padding: 3px 10px;
		border-radius: 999px;
		background: rgba(255, 255, 255, 0.16);
		border: 1px solid rgba(255, 255, 255, 0.2);
		letter-spacing: 1px;
	}

	/*
	 * 大模型接入状态胶囊：三个首页顶部都有，点一下看详情。
	 * 绿点 = 连着大模型，后面写模型名；灰点 = 现在是本地规则；红点 = 智能服务没有在运行
	 */
	.ai-pill {
		display: flex;
		align-items: center;
		gap: 6px;
		font-size: 11.5px;
		padding: 3px 10px;
		border-radius: 999px;
		background: rgba(255, 255, 255, 0.16);
		border: 1px solid rgba(255, 255, 255, 0.2);
		color: #fff;
		cursor: pointer;
		white-space: nowrap;
		max-width: 46vw;
		transition: background 0.2s var(--ease);
	}

	.ai-pill::before {
		content: '';
		width: 6px;
		height: 6px;
		border-radius: 50%;
		background: #6ee7b7;
		box-shadow: 0 0 0 3px rgba(110, 231, 183, 0.22);
		flex-shrink: 0;
	}

	.ai-pill-rule::before {
		background: #cbd5e1;
		box-shadow: 0 0 0 3px rgba(203, 213, 225, 0.2);
	}

	.ai-pill-down::before {
		background: #fca5a5;
		box-shadow: 0 0 0 3px rgba(252, 165, 165, 0.22);
	}

	.ai-pill-text {
		overflow: hidden;
		text-overflow: ellipsis;
	}

	@media (hover: hover) {
		.ai-pill:hover {
			background: rgba(255, 255, 255, 0.26);
		}
	}

	.ai-pill:active {
		transform: scale(0.96);
	}

	.hero-acts {
		display: flex;
		align-items: center;
		gap: 8px;
		flex-shrink: 0;
	}

	/* 头像 + 问候 */
	.hero-user {
		gap: 12px;
		align-items: center;
	}

	.hero-user .hero-avatar {
		width: 54px;
		height: 54px;
		border-radius: 17px;
		font-size: 22px;
	}

	.hero-greet {
		flex: 1;
		min-width: 0;
	}

	.hero-greet .hero-hello {
		font-size: 20px;
	}

	.hero-greet .hero-sub {
		margin-top: 2px;
	}

	.hero-hello {
		font-size: 22px;
		font-weight: 800;
		letter-spacing: 0.3px;
	}

	.hero-sub {
		font-size: 13px;
		opacity: 0.82;
		margin-top: 5px;
	}

	.hero-avatar {
		width: 48px;
		height: 48px;
		border-radius: 15px;
		background: rgba(255, 255, 255, 0.16);
		border: 1px solid rgba(255, 255, 255, 0.25);
		display: flex;
		align-items: center;
		justify-content: center;
		font-size: 22px;
		font-weight: 800;
		flex-shrink: 0;
	}

	.hero-pill {
		display: flex;
		align-items: center;
		gap: 6px;
		font-size: 12px;
		padding: 6px 12px;
		border-radius: 999px;
		background: rgba(255, 255, 255, 0.14);
		border: 1px solid rgba(255, 255, 255, 0.2);
		color: #fff;
		cursor: pointer;
		transition: background 0.2s var(--ease);
		white-space: nowrap;
	}

	@media (hover: hover) {
		.hero-pill:hover {
			background: rgba(255, 255, 255, 0.26);
		}
	}

	.hero-pill:active,
	.hero-logout:active,
	.hero-stat:active {
		transform: scale(0.96);
	}

	.pill-dot {
		width: 6px;
		height: 6px;
		border-radius: 50%;
		background: #34d399;
		display: inline-block;
		box-shadow: 0 0 0 3px rgba(52, 211, 153, 0.25);
	}

	.hero-logout {
		font-size: 12px;
		padding: 6px 14px;
		border-radius: 999px;
		background: rgba(255, 255, 255, 0.1);
		border: 1px solid rgba(255, 255, 255, 0.22);
		color: #fff;
		cursor: pointer;
		transition: background 0.2s var(--ease);
		white-space: nowrap;
	}

	@media (hover: hover) {
		.hero-logout:hover {
			background: rgba(255, 255, 255, 0.22);
		}
	}

	.hero-stats {
		display: grid;
		grid-template-columns: repeat(4, 1fr);
		gap: 8px;
		margin-top: 16px;
	}

	.hero-stat {
		background: rgba(255, 255, 255, 0.1);
		border: 1px solid rgba(255, 255, 255, 0.14);
		border-radius: 14px;
		padding: 10px 4px;
		text-align: center;
		cursor: pointer;
		transition: all 0.2s var(--ease);
		backdrop-filter: blur(4px);
	}

	@media (hover: hover) {
		.hero-stat:hover {
			background: rgba(255, 255, 255, 0.2);
			transform: translateY(-2px);
		}
	}

	.hs-ico {
		font-size: 18px;
		line-height: 1.3;
	}

	.hs-num {
		font-size: 17px;
		line-height: 1.4;
	}

	.hs-label {
		font-size: 11.5px;
		margin-top: 2px;
		opacity: 0.92;
	}

	/* ============================================================
	   菜单磁贴
	   ============================================================ */
	.menu-grid {
		display: grid;
		grid-template-columns: repeat(4, 1fr);
		gap: 10px;
		margin-top: 4px;
	}

	@media (min-width: 760px) {
		.menu-grid {
			grid-template-columns: repeat(7, 1fr);
		}
	}

	.menu-item {
		display: flex;
		flex-direction: column;
		align-items: center;
		justify-content: center;
		gap: 7px;
		padding: 14px 6px 12px;
		border-radius: 14px;
		background: var(--fill);
		border: 1px solid rgba(15, 23, 42, 0.04);
		font-size: 12.5px;
		color: var(--ink-2);
		position: relative;
		cursor: pointer;
		transition: all 0.2s var(--ease);
		text-align: center;
	}

	.menu-icon {
		width: 40px;
		height: 40px;
		border-radius: 13px;
		display: flex;
		align-items: center;
		justify-content: center;
		font-size: 19px;
		background: linear-gradient(135deg, #eef2ff, #e0e7ff);
		transition: transform 0.2s var(--ease);
	}

	@media (hover: hover) {
		.menu-item:hover {
			background: #fff;
			border-color: var(--brand-line);
			transform: translateY(-2px);
			box-shadow: var(--shadow-md);
		}

		.menu-item:hover .menu-icon {
			transform: scale(1.08) rotate(-4deg);
		}
	}

	.menu-item:active {
		transform: scale(0.96);
	}

	/* 磁贴角标：每个入口一种浅色 */
	.mi-blue { background: linear-gradient(135deg, #e0e7ff, #c7d2fe); }
	.mi-green { background: linear-gradient(135deg, #d1fae5, #a7f3d0); }
	.mi-amber { background: linear-gradient(135deg, #fef3c7, #fde68a); }
	.mi-purple { background: linear-gradient(135deg, #ede9fe, #ddd6fe); }
	.mi-rose { background: linear-gradient(135deg, #ffe4e6, #fecdd3); }
	.mi-cyan { background: linear-gradient(135deg, #cffafe, #a5f3fc); }

	/* ============================================================
	   统计卡片
	   ============================================================ */
	.stat-grid {
		display: grid;
		grid-template-columns: repeat(2, 1fr);
		gap: 12px;
		margin-bottom: 16px;
	}

	@media (min-width: 860px) {
		.stat-grid {
			grid-template-columns: repeat(3, 1fr);
		}
	}

	.stat-grid-4 {
		grid-template-columns: repeat(2, 1fr);
	}

	@media (min-width: 860px) {
		.stat-grid-4 {
			grid-template-columns: repeat(4, 1fr);
		}
	}

	.stat-card {
		position: relative;
		background: #fff;
		border-radius: var(--radius);
		padding: 16px 18px;
		box-shadow: var(--shadow-sm);
		border: 1px solid rgba(15, 23, 42, 0.05);
		overflow: hidden;
		transition: transform 0.22s var(--ease), box-shadow 0.22s var(--ease);
	}

	.stat-click {
		cursor: pointer;
	}

	@media (hover: hover) {
		.stat-click:hover {
			transform: translateY(-3px);
			box-shadow: var(--shadow-md);
		}
	}

	.stat-click:active {
		transform: scale(0.98);
	}

	.stat-card::after {
		content: '';
		position: absolute;
		right: -22px;
		top: -22px;
		width: 86px;
		height: 86px;
		border-radius: 50%;
		background: radial-gradient(circle, rgba(79, 70, 229, 0.09), rgba(79, 70, 229, 0) 70%);
		pointer-events: none;
	}

	.stat-top {
		display: flex;
		align-items: center;
		justify-content: space-between;
		margin-bottom: 4px;
	}

	.stat-icon {
		width: 34px;
		height: 34px;
		border-radius: 10px;
		display: flex;
		align-items: center;
		justify-content: center;
		font-size: 16px;
		background: var(--brand-soft);
	}

	.si-blue { background: #eef2ff; }
	.si-green { background: #ecfdf5; }
	.si-amber { background: #fffbeb; }
	.si-purple { background: #f5f3ff; }
	.si-rose { background: #fff1f2; }
	.si-cyan { background: #ecfeff; }

	.stat-num {
		font-size: 26px;
		font-weight: 800;
		color: var(--ink);
		line-height: 1.3;
	}

	.stat-label {
		font-size: 12.5px;
		color: var(--ink-3);
		margin-top: 2px;
	}

	/* 卡片底部的一行补充说明（如“在招 3 · 关闭 2”） */
	.stat-foot {
		font-size: 11.5px;
		color: var(--muted);
		margin-top: 6px;
	}

	/* ============================================================
	   头像：按名字取一种底色，同一个人在哪个页面都是同一个颜色
	   ============================================================ */
	.avatar {
		width: 46px;
		height: 46px;
		border-radius: 15px;
		display: flex;
		align-items: center;
		justify-content: center;
		font-weight: 800;
		font-size: 18px;
		color: #fff;
		background: var(--brand-gradient);
		flex-shrink: 0;
	}

	.avatar-sm {
		width: 30px;
		height: 30px;
		border-radius: 10px;
		font-size: 13px;
	}

	.avatar-lg {
		width: 62px;
		height: 62px;
		border-radius: 20px;
		font-size: 25px;
	}

	.av-0 { background: linear-gradient(135deg, #6366f1, #8b5cf6); }
	.av-1 { background: linear-gradient(135deg, #0ea5e9, #06b6d4); }
	.av-2 { background: linear-gradient(135deg, #10b981, #14b8a6); }
	.av-3 { background: linear-gradient(135deg, #f59e0b, #f97316); }
	.av-4 { background: linear-gradient(135deg, #ec4899, #f43f5e); }
	.av-5 { background: linear-gradient(135deg, #8b5cf6, #d946ef); }
	.av-6 { background: linear-gradient(135deg, #14b8a6, #06b6d4); }
	.av-7 { background: linear-gradient(135deg, #64748b, #475569); }

	/* ============================================================
	   列表行（分组列表）
	   ============================================================ */
	.cell-list {
		background: #fff;
		border: 1px solid rgba(15, 23, 42, 0.05);
		border-radius: var(--radius);
		box-shadow: var(--shadow-sm);
		overflow: hidden;
		margin-bottom: 14px;
	}

	.cell {
		display: flex;
		align-items: center;
		gap: 12px;
		padding: 14px 16px;
		transition: background 0.15s var(--ease);
	}

	.cell-click {
		cursor: pointer;
	}

	.cell-click:active {
		background: var(--fill);
	}

	.cell + .cell {
		border-top: 1px solid #f1f4f9;
	}

	.cell-ico {
		width: 36px;
		height: 36px;
		border-radius: 11px;
		display: flex;
		align-items: center;
		justify-content: center;
		font-size: 17px;
		background: var(--fill);
		flex-shrink: 0;
	}

	.cell-main {
		flex: 1;
		min-width: 0;
	}

	.cell-title {
		font-size: 14.5px;
		font-weight: 600;
		color: var(--ink);
	}

	.cell-desc {
		font-size: 12px;
		color: var(--muted);
		margin-top: 2px;
	}

	.cell-arrow {
		color: #c3cad8;
		font-size: 16px;
		flex-shrink: 0;
	}

	/* 键值对：左边固定的标签，右边是内容 */
	.kv {
		display: flex;
		align-items: flex-start;
		font-size: 13px;
		color: var(--ink-2);
		margin-top: 8px;
		line-height: 1.6;
	}

	.kv-k {
		width: 76px;
		flex-shrink: 0;
		color: var(--muted);
		font-size: 12.5px;
	}

	.kv-v {
		flex: 1;
		min-width: 0;
	}

	.info-line {
		font-size: 13px;
		color: var(--ink-2);
		margin-top: 6px;
		line-height: 1.6;
	}

	.info-label {
		display: inline-block;
		width: 72px;
		color: var(--muted);
		font-size: 12.5px;
	}

	/* ============================================================
	   空状态 / 加载 / 骨架屏
	   ============================================================ */
	.empty {
		text-align: center;
		color: var(--muted);
		padding: 40px 16px;
		font-size: 13px;
	}

	.empty-ico {
		width: 68px;
		height: 68px;
		margin: 0 auto 12px;
		border-radius: 50%;
		background: var(--brand-soft);
		display: flex;
		align-items: center;
		justify-content: center;
		font-size: 32px;
	}

	.empty-title {
		font-size: 15px;
		font-weight: 600;
		color: var(--ink-2);
		margin-bottom: 4px;
	}

	.empty-desc {
		font-size: 12.5px;
		color: var(--muted);
		line-height: 1.7;
		margin-bottom: 4px;
	}

	.empty .btn {
		margin-top: 12px;
	}

	.load-more {
		display: block;
		width: fit-content;
		margin: 14px auto;
		padding: 8px 26px;
		border-radius: 999px;
		background: #fff;
		border: 1px solid var(--brand-soft-2);
		color: var(--brand);
		font-size: 13px;
		font-weight: 500;
		cursor: pointer;
		transition: all 0.2s var(--ease);
		box-shadow: var(--shadow-sm);
	}

	@media (hover: hover) {
		.load-more:hover {
			background: var(--brand-soft);
			transform: translateY(-1px);
		}
	}

	.list-end {
		text-align: center;
		color: #c0c8d8;
		font-size: 12px;
		padding: 16px 0 6px;
		letter-spacing: 1px;
	}

	.spinner {
		width: 16px;
		height: 16px;
		border: 2px solid var(--brand-line);
		border-top-color: var(--brand);
		border-radius: 50%;
		animation: spin 0.8s linear infinite;
		display: inline-block;
		vertical-align: middle;
		margin-right: 6px;
	}

	@keyframes spin {
		to {
			transform: rotate(360deg);
		}
	}

	.skeleton {
		background: linear-gradient(90deg, #eef1f6 25%, #f8fafc 37%, #eef1f6 63%);
		background-size: 400% 100%;
		animation: shimmer 1.4s ease infinite;
		border-radius: 10px;
	}

	@keyframes shimmer {
		0% {
			background-position: 100% 0;
		}

		100% {
			background-position: -100% 0;
		}
	}

	/* ============================================================
	   进度：条形 + 环形
	   ============================================================ */
	.bar-track {
		height: 8px;
		background: #eef1f6;
		border-radius: 999px;
		overflow: hidden;
		flex: 1;
		margin: 0 12px;
	}

	.bar-fill {
		height: 100%;
		background: var(--brand-gradient);
		border-radius: 999px;
		transition: width 0.6s var(--ease);
	}

	/* 环形分数：底色用 conic-gradient 画在 .ring 上（页面里按分数拼 style），中间盖一个白圆写数字 */
	.ring {
		width: 84px;
		height: 84px;
		border-radius: 50%;
		display: flex;
		align-items: center;
		justify-content: center;
		flex-shrink: 0;
	}

	.ring-sm {
		width: 64px;
		height: 64px;
	}

	.ring-inner {
		width: 68px;
		height: 68px;
		border-radius: 50%;
		background: #fff;
		display: flex;
		flex-direction: column;
		align-items: center;
		justify-content: center;
	}

	.ring-sm .ring-inner {
		width: 52px;
		height: 52px;
	}

	.ring-num {
		font-size: 24px;
		font-weight: 800;
		color: var(--ink);
		line-height: 1.1;
	}

	.ring-sm .ring-num {
		font-size: 18px;
	}

	.ring-unit {
		font-size: 10px;
		color: var(--muted);
	}

	/* ============================================================
	   步骤条（横向，看投递走到哪一步）
	   用法：steps 里 done 的画实心、current 的画空心带光晕，其余灰色
	   ============================================================ */
	.steps {
		display: flex;
		align-items: flex-start;
		padding: 14px 0 4px;
	}

	.step {
		flex: 1;
		position: relative;
		text-align: center;
		font-size: 11.5px;
		color: var(--muted);
		line-height: 1.4;
	}

	/* 每个点左侧的连线；第一个点没有 */
	.step::before {
		content: '';
		position: absolute;
		top: 9px;
		left: -50%;
		width: 100%;
		height: 2px;
		background: var(--line);
	}

	.step:first-child::before {
		display: none;
	}

	.step.done::before,
	.step.current::before {
		background: var(--brand);
	}

	.step-dot {
		width: 20px;
		height: 20px;
		border-radius: 50%;
		background: #fff;
		border: 2px solid var(--line);
		margin: 0 auto 6px;
		position: relative;
		z-index: 1;
		display: flex;
		align-items: center;
		justify-content: center;
		font-size: 11px;
		color: #fff;
		box-sizing: border-box;
	}

	.step.done .step-dot {
		background: var(--brand);
		border-color: var(--brand);
	}

	.step.current .step-dot {
		border-color: var(--brand);
		box-shadow: 0 0 0 4px var(--brand-soft);
	}

	.step.current .step-dot::after {
		content: '';
		width: 8px;
		height: 8px;
		border-radius: 50%;
		background: var(--brand);
	}

	.step.current {
		color: var(--brand);
		font-weight: 600;
	}

	.step.done {
		color: var(--ink-3);
	}

	/* 终态（录用 / 不合适）画成绿色或红色 */
	.step.good.done .step-dot {
		background: var(--green);
		border-color: var(--green);
	}

	.step.good.done::before {
		background: var(--green);
	}

	.step.bad.done .step-dot {
		background: var(--red);
		border-color: var(--red);
	}

	.step.bad.done::before {
		background: var(--red);
	}

	/* ============================================================
	   日期块：面试卡片左边那个“几月几日”，面试列表和首页的日程提示共用
	   ============================================================ */
	.date-tile {
		width: 56px;
		padding: 8px 0 6px;
		border-radius: 14px;
		background: var(--brand-gradient);
		color: #fff;
		text-align: center;
		flex-shrink: 0;
		box-shadow: 0 8px 18px -8px rgba(79, 70, 229, 0.55);
	}

	/* 已结束 / 已取消的面试：日期块变灰 */
	.date-tile.past {
		background: var(--fill);
		color: var(--ink-3);
		box-shadow: none;
		border: 1px solid var(--line);
	}

	.date-day {
		font-size: 22px;
		line-height: 1.2;
	}

	.date-month {
		font-size: 11px;
		opacity: 0.9;
	}

	/* ============================================================
	   时间线（纵向）：智能体协作记录用，一条竖线把几步串起来
	   ============================================================ */
	.timeline {
		position: relative;
	}

	.tl-item {
		position: relative;
		padding: 0 0 16px 34px;
	}

	.tl-item:last-child {
		padding-bottom: 0;
	}

	.tl-item::before {
		content: '';
		position: absolute;
		left: 11px;
		top: 26px;
		bottom: 0;
		width: 2px;
		background: var(--brand-soft-2);
	}

	.tl-item:last-child::before {
		display: none;
	}

	.tl-dot {
		position: absolute;
		left: 0;
		top: 0;
		width: 24px;
		height: 24px;
		border-radius: 50%;
		background: var(--brand-gradient);
		color: #fff;
		font-size: 12px;
		font-weight: 700;
		display: flex;
		align-items: center;
		justify-content: center;
		box-shadow: 0 4px 10px -3px rgba(79, 70, 229, 0.5);
	}

	.tl-dot-rule {
		background: #94a3b8;
		box-shadow: none;
	}

	.tl-dot-none {
		background: #e2e8f0;
		color: var(--muted);
		box-shadow: none;
	}

	.tl-head {
		display: flex;
		align-items: center;
		flex-wrap: wrap;
		gap: 6px;
		min-height: 24px;
	}

	.tl-name {
		font-size: 14.5px;
		font-weight: 700;
		color: var(--ink);
		margin-right: 2px;
	}

	.tl-desc {
		font-size: 12.5px;
		color: var(--muted);
		line-height: 1.6;
		margin-top: 2px;
	}

	.tl-output {
		font-size: 13px;
		color: var(--ink);
		line-height: 1.65;
		background: var(--fill);
		border: 1px solid #eef1f6;
		border-radius: var(--radius-sm);
		padding: 9px 12px;
		margin: 8px 0;
	}

	.tl-hand {
		display: flex;
		align-items: flex-start;
		gap: 5px;
		font-size: 12px;
		color: var(--ink-3);
		line-height: 1.6;
		margin-top: 4px;
	}

	.tl-hand-ico {
		color: var(--brand);
		flex-shrink: 0;
	}

	.tl-meta {
		font-size: 11.5px;
		color: var(--muted);
		margin-top: 4px;
	}

	/* ============================================================
	   提示条
	   ============================================================ */
	.notice {
		display: flex;
		align-items: flex-start;
		gap: 10px;
		padding: 12px 14px;
		border-radius: 12px;
		font-size: 12.5px;
		line-height: 1.65;
		margin-bottom: 12px;
		background: var(--brand-soft);
		color: #4338ca;
		border: 1px solid var(--brand-soft-2);
	}

	.notice-ico {
		flex-shrink: 0;
		font-size: 16px;
		line-height: 1.4;
	}

	.notice-warn {
		background: var(--amber-soft);
		color: #b45309;
		border-color: #fde68a;
	}

	.notice-success {
		background: var(--green-soft);
		color: #047857;
		border-color: #d1fae5;
	}

	.notice-gray {
		background: var(--fill);
		color: var(--ink-3);
		border-color: var(--line);
	}

	.notice-title {
		font-weight: 700;
		margin-bottom: 2px;
	}

	/* 带图标和渐变底的大块提示（推荐区） */
	.banner {
		position: relative;
		overflow: hidden;
		display: flex;
		gap: 12px;
		align-items: center;
		background: linear-gradient(135deg, #eef2ff 0%, #f5f3ff 100%);
		border: 1px solid var(--brand-soft-2);
		border-radius: var(--radius);
		padding: 14px 16px;
		margin-bottom: 14px;
	}

	.banner-ico {
		width: 42px;
		height: 42px;
		border-radius: 13px;
		background: var(--brand-gradient);
		color: #fff;
		display: flex;
		align-items: center;
		justify-content: center;
		font-size: 19px;
		flex-shrink: 0;
		box-shadow: 0 8px 18px -8px rgba(79, 70, 229, 0.6);
	}

	.banner-title {
		font-size: 14.5px;
		font-weight: 700;
		color: var(--ink);
	}

	.banner-desc {
		font-size: 12px;
		color: var(--ink-3);
		margin-top: 2px;
		line-height: 1.6;
	}

	/* ============================================================
	   吸底操作栏 / 悬浮按钮 / 回到顶部
	   ============================================================ */
	.action-bar {
		position: fixed;
		left: 0;
		right: 0;
		bottom: 0;
		background: rgba(255, 255, 255, 0.92);
		backdrop-filter: blur(12px);
		border-top: 1px solid rgba(15, 23, 42, 0.07);
		z-index: 20;
		padding: 10px 16px;
		padding-bottom: calc(10px + env(safe-area-inset-bottom));
	}

	.action-bar-inner {
		max-width: 1200px;
		margin: 0 auto;
		display: flex;
		align-items: center;
		gap: 10px;
	}

	.fab {
		position: fixed;
		right: 18px;
		bottom: calc(28px + env(safe-area-inset-bottom));
		z-index: 15;
		display: flex;
		align-items: center;
		gap: 6px;
		padding: 13px 22px;
		border-radius: 999px;
		background: var(--brand-gradient);
		color: #fff;
		font-size: 14px;
		font-weight: 600;
		box-shadow: var(--shadow-lg);
		cursor: pointer;
		transition: transform 0.18s var(--ease);
		animation: pageIn 0.3s var(--ease) backwards;
	}

	.fab:active {
		transform: scale(0.94);
	}

	/* 回到顶部：往上让一格，右下角的位置留给智能助手的悬浮按钮 */
	.back-top {
		position: fixed;
		right: 18px;
		bottom: calc(146px + env(safe-area-inset-bottom));
		z-index: 15;
		width: 42px;
		height: 42px;
		border-radius: 50%;
		background: #fff;
		color: var(--brand);
		box-shadow: var(--shadow-md);
		display: flex;
		align-items: center;
		justify-content: center;
		font-size: 18px;
		border: 1px solid var(--brand-soft-2);
		cursor: pointer;
		animation: slideUp 0.2s var(--ease) backwards;
	}

	.back-top:active {
		transform: scale(0.96);
	}

	/* ============================================================
	   弹层：半透明遮罩 + 居中卡片（如“选择简历投递”）。点遮罩关闭，点卡片内部不关
	   ============================================================ */
	.mask {
		position: fixed;
		left: 0;
		right: 0;
		top: 0;
		bottom: 0;
		z-index: 50;
		background: rgba(15, 23, 42, 0.45);
		display: flex;
		align-items: center;
		justify-content: center;
		padding: 20px;
		box-sizing: border-box;
		animation: fadeIn 0.2s ease backwards;
	}

	.dialog {
		width: 100%;
		max-width: 440px;
		max-height: 86vh;
		overflow-y: auto;
		background: #fff;
		border-radius: 20px;
		padding: 20px;
		box-sizing: border-box;
		box-shadow: 0 30px 70px -20px rgba(15, 23, 42, 0.45);
		animation: slideUp 0.28s var(--ease) backwards;
	}

	.dlg-head {
		display: flex;
		align-items: center;
		justify-content: space-between;
		margin-bottom: 14px;
	}

	.dlg-title {
		font-size: 17px;
		font-weight: 700;
		color: var(--ink);
	}

	.dlg-close {
		width: 28px;
		height: 28px;
		border-radius: 50%;
		background: var(--fill);
		color: var(--muted);
		font-size: 12px;
		display: flex;
		align-items: center;
		justify-content: center;
		cursor: pointer;
	}

	.dlg-foot {
		display: flex;
		gap: 10px;
		margin-top: 4px;
	}

	/* 弹层里的选项行（如选哪份简历） */
	.option {
		display: flex;
		align-items: center;
		gap: 8px;
		padding: 11px 12px;
		border: 1px solid var(--line);
		border-radius: 12px;
		margin-bottom: 10px;
		font-size: 13.5px;
		cursor: pointer;
		transition: all 0.18s var(--ease);
		background: #fff;
		color: var(--ink-2);
	}

	.option.active {
		border-color: #818cf8;
		background: var(--brand-soft);
		color: var(--brand);
		font-weight: 600;
	}

	.option-check {
		color: var(--brand);
		flex-shrink: 0;
	}

	/* 行尾的小操作（如“复制”） */
	.copy-act {
		flex-shrink: 0;
		font-size: 12px;
		color: var(--brand);
		font-weight: 600;
		cursor: pointer;
		margin-left: 8px;
	}

	/* ============================================================
	   管理员监管列表里的记录卡（平台投递 / 平台面试 / 人才库三个页面共用）
	   ============================================================ */
	.rec-head {
		display: flex;
		align-items: flex-start;
		justify-content: space-between;
		gap: 10px;
	}

	.rec-title {
		font-size: 15.5px;
		font-weight: 700;
		color: var(--ink);
		line-height: 1.45;
	}

	.rec-sub {
		font-size: 12.5px;
		color: var(--ink-3);
		margin-top: 2px;
	}

	.rec-head .tag {
		margin: 0;
		flex-shrink: 0;
	}

	.rec-lines {
		background: var(--fill);
		border-radius: 12px;
		padding: 4px 12px;
		margin-top: 12px;
	}

	.rec-line {
		display: flex;
		align-items: flex-start;
		font-size: 12.5px;
		color: var(--ink-2);
		padding: 6px 0;
		line-height: 1.6;
	}

	.rec-line + .rec-line {
		border-top: 1px solid #eef1f6;
	}

	.rec-ico {
		width: 20px;
		flex-shrink: 0;
		text-align: center;
		margin-right: 4px;
	}

	/* 记录卡里的一行标签（技能、人才标签） */
	.rec-tags {
		display: flex;
		flex-wrap: wrap;
		gap: 6px;
		margin-top: 12px;
	}

	.rec-tags .tag {
		margin: 0;
	}

	.rec-foot {
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: 10px;
		margin-top: 12px;
		padding-top: 12px;
		border-top: 1px solid #f1f4f9;
		font-size: 12.5px;
		color: var(--ink-3);
	}

	/* ============================================================
	   分数徽标等小元素
	   ============================================================ */
	.job-title {
		font-size: 16px;
		font-weight: 700;
		color: var(--ink);
		line-height: 1.4;
	}

	.salary {
		color: var(--orange);
		font-weight: 800;
		font-size: 15px;
		white-space: nowrap;
	}

	/* 匹配分徽标：大模型算的是品牌色；规则算的、还在算的用灰色（class 写在页面上） */
	.score-badge {
		background: var(--brand-soft);
		color: var(--brand);
		font-weight: 700;
		padding: 3px 12px;
		border-radius: 999px;
		font-size: 12.5px;
		white-space: nowrap;
	}

	.score-badge.score-rule,
	.score-badge.score-pending {
		background: #f1f5f9;
		color: #64748b;
	}

	.score-badge.score-pending::before {
		content: '';
		display: inline-block;
		width: 10px;
		height: 10px;
		border: 2px solid #cbd5e1;
		border-top-color: #64748b;
		border-radius: 50%;
		vertical-align: -1px;
		margin-right: 5px;
		animation: spin 0.8s linear infinite;
	}

	.score-badge.score-rule {
		font-weight: 600;
	}

	.badge {
		display: inline-block;
		min-width: 16px;
		padding: 0 5px;
		height: 16px;
		line-height: 16px;
		background: var(--red);
		color: #fff;
		font-size: 10px;
		border-radius: 8px;
		margin-left: 3px;
		text-align: center;
		vertical-align: top;
	}
</style>
