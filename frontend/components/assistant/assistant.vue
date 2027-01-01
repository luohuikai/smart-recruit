<template>
	<view>
		<!-- 悬浮入口：登录后的每个页面右下角都有（登录、注册、文字面试页除外，那几页不打扰） -->
		<view class="as-fab" v-if="loggedIn" @click="toggle">💬</view>

		<!-- 聊天弹窗：手机上从底部弹出，宽屏上停在右下角 -->
		<view class="as-mask" v-if="open" @click="close" @touchmove.stop.prevent>
			<view class="as-sheet" @click.stop @touchmove.stop>
				<view class="as-head">
					<view class="as-head-left">
						<text class="as-title">智能助手</text>
						<view class="as-status" :class="'as-status-' + aiStatus.level">
							<view class="as-status-dot"></view>
							<text>{{ aiStatus.text }}</text>
						</view>
					</view>
					<view class="as-head-acts">
						<text class="as-head-btn" :class="{ active: showHistory }" @click="toggleHistory">历史</text>
						<text class="as-head-btn" @click="newConversation">新对话</text>
						<text class="dlg-close" @click="close">✕</text>
					</view>
				</view>

				<!-- 历史对话：点一个就切过去 -->
				<scroll-view scroll-y class="as-list" v-if="showHistory">
					<view class="as-tip" v-if="!history.length">{{ historyLoaded ? '还没有历史对话' : '正在读取…' }}</view>
					<view class="as-hist" :class="{ active: conversation && c.id === conversation.id }" v-for="c in history" :key="c.id"
						@click="pickConversation(c)">
						<view class="as-hist-title">{{ c.title || '（没有标题）' }}</view>
						<view class="as-hist-sub">{{ c.messageCount }} 条消息 · {{ agoText(c.updatedAt) }}</view>
					</view>
				</scroll-view>

				<!-- 消息 -->
				<scroll-view scroll-y class="as-list" v-else :scroll-into-view="anchor" scroll-with-animation>
					<view class="as-error" v-if="loadError">
						<text>{{ loadError }}</text>
						<text class="as-retry" @click="load">重试</text>
					</view>
					<view class="as-welcome" v-if="!loadError && !messages.length && !sending">
						<view class="as-welcome-title">你好，我是智能助手</view>
						<view class="as-welcome-text">可以问我你在平台里的数据——投递、面试、岗位、招聘进展，我会先查再回答；也可以聊求职和招聘上的问题。</view>
						<view class="as-chips">
							<text class="as-chip" v-for="s in suggestions" :key="s" @click="ask(s)">{{ s }}</text>
						</view>
					</view>
					<view class="as-msg" :class="m.role === 'USER' ? 'as-msg-mine' : 'as-msg-ai'" v-for="m in messages" :key="m.id"
						:id="'as-m-' + m.id">
						<view class="as-bubble">
							<view class="as-meta" v-if="m.role === 'ASSISTANT' && (sourceText(m) || m.toolLabel)">
								<text class="as-src" :class="{ rule: m.source === 'RULE' }" v-if="sourceText(m)">{{ sourceText(m) }}</text>
								<text class="as-tool" v-if="m.toolLabel">查了：{{ m.toolLabel }}</text>
							</view>
							<text class="as-text">{{ m.content }}</text>
						</view>
						<view class="as-fallback" v-if="fallbackNote(m)">{{ fallbackNote(m) }}</view>
					</view>
					<!-- 等回答：还没开口时三个点在跳，开口以后显示已经说出来的部分 -->
					<view class="as-msg as-msg-ai" id="as-bottom" v-if="sending">
						<view class="as-bubble" :class="{ 'as-bubble-typing': !partial }">
							<view v-if="partial"><text class="as-text">{{ partial }}</text><text class="as-caret"></text></view>
							<view class="as-typing" v-else>
								<view class="as-dot"></view>
								<view class="as-dot"></view>
								<view class="as-dot"></view>
								<text class="as-typing-text">正在想…</text>
							</view>
						</view>
					</view>
				</scroll-view>

				<view class="as-input-row">
					<input class="as-input" v-model="input" :maxlength="1000" confirm-type="send" :focus="autoFocus"
						placeholder="问我平台里的数据，或求职、招聘上的问题" @confirm="send" />
					<button class="as-send" :class="{ ready: canSend }" :disabled="!canSend" @click="send">发送</button>
				</view>
				<view class="as-foot-note">回答由大模型生成，仅供参考；涉及的数据以页面里的为准。</view>
			</view>
		</view>
	</view>
</template>

<script>
	import { getSilent, post, AI_TIMEOUT } from '../../utils/request.js'
	import { fmtTime, agoText, aiNote, aiModelName, aiStatusView } from '../../utils/format.js'
	import { loadAiStatus } from '../../utils/ai-status.js'

	// 等回答时多久取一次已经说出来的部分
	const STREAM_INTERVAL = 600
	// 取流式进度的请求自己最多等多久：它只是锦上添花，不能拖住页面
	const STREAM_TIMEOUT = 5000
	// 发一句话要等“选查询 + 查数据 + 生成回答”三步，比单个大模型接口再宽一些
	const SEND_TIMEOUT = AI_TIMEOUT + 30000
	// 一句话最长多少字（和后端一致）
	const QUESTION_MAX = 1000
	// 打开时发现最后一句是用户的话、还没有回答：最多再等多久
	const RESUME_MAX_MS = 150000
	// 接着等别人那一句时，流式进度说“结束了 / 没有进行中的”，隔多久重新读一次对话
	const SETTLE_INTERVAL = 3000

	// 智能助手：uni-app 的 easycom 约定——components/assistant/assistant.vue 在页面里直接写 <assistant />，不用注册。
	// 数据从 /biz/assistant/* 取；能查什么由后端按角色决定，这里只负责问、等、显示
	export default {
		data() {
			return {
				loggedIn: false,
				open: false,
				showHistory: false,
				// 第一次打开时读过对话了没有
				loaded: false,
				loadError: '',
				conversation: null,
				messages: [],
				suggestions: [],
				history: [],
				historyLoaded: false,
				input: '',
				// 这一句发出去了，在等回答
				sending: false,
				// 回答已经说出来的部分
				partial: '',
				aiStatus: { text: '', level: 'loading' },
				streamTimer: null,
				waitStart: 0,
				lastSettle: 0,
				// 每发一句话加一；回来的是不是这一句，靠它认
				token: 0
			}
		},
		computed: {
			canSend() {
				return !this.sending && !!this.input.trim()
			},
			// 每次有新内容都滚到底
			anchor() {
				if (this.sending) return 'as-bottom'
				const last = this.messages[this.messages.length - 1]
				return last ? 'as-m-' + last.id : ''
			},
			// 刚打开、还没有对话时直接把光标放到输入框里
			autoFocus() {
				return this.open && !this.showHistory && !this.messages.length
			}
		},
		created() {
			this.loggedIn = !!uni.getStorageSync('token')
			// 正在路上的那一次发送。不放进 data：页面不用跟着它变，只需要知道有没有
			this.pending = null
		},
		beforeUnmount() {
			this.stopWaiting()
		},
		methods: {
			fmtTime,
			agoText,
			toggle() {
				this.open ? this.close() : this.show()
			},
			show() {
				this.open = true
				this.loadAiStatus()
			// 有一句还在等（关掉弹窗的时候停了轮询）：接着取；否则从后端读最近的对话
			if (this.pending) this.startStreamPolling()
				else this.load()
			},
			close() {
				// 不看的时候不轮询。这一句的回答照样会存进对话，下次打开还能看到
				this.open = false
				this.showHistory = false
				this.stopWaiting()
			},
			loadAiStatus() {
				loadAiStatus().then(status => {
					this.aiStatus = aiStatusView(status)
				})
			},
			apply(view) {
				this.conversation = view.conversation || null
				this.messages = view.messages || []
				this.suggestions = view.suggestions || []
				this.loadError = ''
			},
			load() {
				return getSilent('/biz/assistant/open').then(view => {
					this.loaded = true
					this.apply(view)
					if (this.open) this.resumeIfNeeded()
				}).catch(err => {
					this.loadError = (err && err.message) || '对话没能加载出来'
				})
			},
			// 最后一句是用户的话、还没有回答：多半是在别的页面上问的，回答还在生成——接着等
			resumeIfNeeded() {
				const last = this.messages[this.messages.length - 1]
				this.stopWaiting()
				if (!last || last.role !== 'USER') {
					this.sending = false
					this.partial = ''
					return
				}
				this.sending = true
				this.partial = ''
				this.waitStart = Date.now()
				this.lastSettle = 0
				this.startStreamPolling()
			},

			ask(text) {
				this.send(text)
			},
			send(text) {
				// 点按钮、按回车传来的是事件对象，这时发输入框里的字；例句传来的是那句话
				const content = String((typeof text === 'string' && text) || this.input || '').trim()
				if (!content || this.sending) return
				if (content.length > QUESTION_MAX) {
					uni.showToast({ title: '问题不能超过 ' + QUESTION_MAX + ' 字', icon: 'none' })
					return
				}
				this.stopWaiting()
				this.showHistory = false
				this.loadError = ''
				this.sending = true
				this.partial = ''
				this.input = ''
				this.waitStart = Date.now()
				const token = ++this.token
				const known = this.conversation && this.conversation.id
				this.pending = (known ? Promise.resolve(known) : this.newConversationId()).then(id => {
					// 这句话先显示在右边；后端也是先存它、再去问模型
					this.messages.push({ id: 'pending-' + token, role: 'USER', content })
					this.startStreamPolling()
					return post('/biz/assistant/send', { conversationId: id, content }, { timeout: SEND_TIMEOUT })
				})
				this.pending.then(data => {
					if (token === this.token) this.answered(data)
				}, err => {
					if (token === this.token) this.failed(err, content)
				})
			},
			// 新对话的编号：发第一句话之前先把对话建好，流式进度是按编号取的
			newConversationId() {
				return post('/biz/assistant/conversations').then(view => {
					this.apply(view)
					this.historyLoaded = false
					return view.conversation.id
				})
			},
			answered(data) {
				this.finishWaiting()
				if (data && data.conversation) this.conversation = data.conversation
				if (data && data.message) this.messages.push(data.message)
			},
			failed(err, content) {
				const token = this.token
				const id = this.conversation && this.conversation.id
				this.finishWaiting()
				if (!id) {
					this.restore(content)
					return
				}
				// 问的话后端是先存的：重新读一遍对话——存上了就留着（回答还没来的接着等），没存上放回输入框
				getSilent('/biz/assistant/conversations/' + id).then(view => {
					if (token !== this.token) return
					this.apply(view)
					const last = this.messages[this.messages.length - 1]
					if (!this.messages.some(m => m.role === 'USER' && m.content === content)) {
						this.input = content
					} else if (last && last.role === 'USER') {
						this.resumeIfNeeded()
					}
				}).catch(() => {
					if (token === this.token) this.restore(content)
				})
			},
			restore(content) {
				this.messages = this.messages.filter(m => !String(m.id).startsWith('pending-'))
				this.input = content
			},
			finishWaiting() {
				this.pending = null
				this.sending = false
				this.partial = ''
				this.stopWaiting()
				if (this.historyLoaded) this.loadHistory()
			},

			// 等回答的这段时间里每隔一小会儿取一次已经说出来的部分，边生成边显示
			startStreamPolling() {
				const id = this.conversation && this.conversation.id
				if (!id || !this.sending) return
				this.stopWaiting()
				const token = this.token
				const mine = () => this.open && this.sending && token === this.token && !!this.conversation && this.conversation.id === id
				const tick = () => {
					// 关掉弹窗、换了一句或者回答已经到了，就不再取
					if (!mine()) return
					getSilent('/biz/assistant/conversations/' + id + '/stream', undefined, { timeout: STREAM_TIMEOUT }).then(s => {
						if (!mine()) return
						if (s && s.phase === 'speaking' && s.partial) this.partial = s.partial
						// 接着等别人那一句时本地没有挂着的请求：流式进度说结束了就读一次对话；
						// 一直说“没有进行中的”（还没登记上，或者智能服务没在运行）隔一会儿读一次
						if (!this.pending && s && s.phase !== 'thinking' && s.phase !== 'speaking'
							&& Date.now() - this.lastSettle > (s.phase === 'done' ? 1000 : SETTLE_INTERVAL)) this.settle(id, token)
					}).catch(() => {})
					this.streamTimer = setTimeout(tick, STREAM_INTERVAL)
				}
				this.streamTimer = setTimeout(tick, STREAM_INTERVAL)
			},
			settle(id, token) {
				this.lastSettle = Date.now()
				getSilent('/biz/assistant/conversations/' + id).then(view => {
					if (!this.sending || token !== this.token) return
					this.apply(view)
					const last = this.messages[this.messages.length - 1]
					if (last && last.role === 'ASSISTANT') {
						this.finishWaiting()
					} else if (Date.now() - this.waitStart > RESUME_MAX_MS) {
						// 等得够久了还没有回答：不再等，用户可以再问一次
						this.finishWaiting()
					}
				}).catch(() => {})
			},
			stopWaiting() {
				if (this.streamTimer) clearTimeout(this.streamTimer)
				this.streamTimer = null
			},

			toggleHistory() {
				this.showHistory = !this.showHistory
				if (this.showHistory) this.loadHistory()
			},
			loadHistory() {
				return getSilent('/biz/assistant/conversations').then(list => {
					this.history = list || []
					this.historyLoaded = true
				}).catch(() => {})
			},
			pickConversation(c) {
				if (this.sending) {
					uni.showToast({ title: '等这一句回答完再看别的对话', icon: 'none' })
					return
				}
				this.showHistory = false
				getSilent('/biz/assistant/conversations/' + c.id).then(view => {
					this.apply(view)
					this.resumeIfNeeded()
				}).catch(err => {
					this.loadError = (err && err.message) || '对话没能加载出来'
				})
			},
			newConversation() {
				if (this.sending) {
					uni.showToast({ title: '等这一句回答完再开新对话', icon: 'none' })
					return
				}
				this.showHistory = false
				// 已经是空的就不用再建
				if (this.conversation && !this.messages.length) return
				post('/biz/assistant/conversations').then(view => {
					this.apply(view)
					this.historyLoaded = false
				}).catch(() => {})
			},

			// 助手这句话的来源：大模型写模型名，本地规则写“规则”
			sourceText(m) {
				if (m.source === 'RULE') return '规则'
				return aiModelName(m.aiMeta) || (m.source === 'MODEL' ? '大模型' : '')
			},
			// 退回本地规则的原因。智能服务没在运行时那句话本身已经说明了，不再加注
			fallbackNote(m) {
				return m.aiMeta && m.aiMeta.fallbackReason ? aiNote(m.aiMeta) : ''
			}
		}
	}
</script>

<style>
	/* 悬浮入口：固定在右下角，让开吸底操作栏（约 64px 高） */
	.as-fab {
		position: fixed;
		right: 18px;
		bottom: calc(84px + env(safe-area-inset-bottom));
		z-index: 30;
		width: 48px;
		height: 48px;
		border-radius: 50%;
		background: var(--brand-gradient);
		display: flex;
		align-items: center;
		justify-content: center;
		font-size: 22px;
		box-shadow: var(--shadow-lg);
		cursor: pointer;
		transition: transform 0.18s var(--ease);
		animation: pageIn 0.3s var(--ease) backwards;
	}

	.as-fab:active {
		transform: scale(0.94);
	}

	.as-mask {
		position: fixed;
		left: 0;
		right: 0;
		top: 0;
		bottom: 0;
		z-index: 60;
		background: rgba(15, 23, 42, 0.45);
		display: flex;
		align-items: flex-end;
		justify-content: center;
		animation: fadeIn 0.2s ease backwards;
	}

	.as-sheet {
		width: 100%;
		max-width: 560px;
		height: 78vh;
		display: flex;
		flex-direction: column;
		background: #fff;
		border-radius: 20px 20px 0 0;
		padding: 14px 16px calc(12px + env(safe-area-inset-bottom));
		box-sizing: border-box;
		box-shadow: 0 -20px 50px -20px rgba(15, 23, 42, 0.35);
		animation: asSheetUp 0.28s var(--ease) backwards;
	}

	/* 宽屏（电脑浏览器）：停在右下角、悬浮按钮的上方，像个独立的小窗 */
	@media (min-width: 768px) {
		.as-mask {
			align-items: flex-end;
			justify-content: flex-end;
			padding: 0 24px calc(150px) 24px;
		}

		.as-sheet {
			width: 440px;
			height: 620px;
			max-height: calc(100vh - 190px);
			border-radius: 20px;
			animation: slideUp 0.28s var(--ease) backwards;
		}
	}

	@keyframes asSheetUp {
		from {
			transform: translateY(40px);
			opacity: 0;
		}

		to {
			transform: translateY(0);
			opacity: 1;
		}
	}

	.as-head {
		display: flex;
		align-items: center;
		justify-content: space-between;
		margin-bottom: 10px;
		flex-shrink: 0;
	}

	.as-head-left {
		display: flex;
		align-items: center;
		gap: 10px;
		min-width: 0;
	}

	.as-title {
		font-size: 17px;
		font-weight: 700;
		color: var(--ink);
	}

	/* 标题旁边：现在回答的是大模型、本地规则，还是智能服务没在运行 */
	.as-status {
		display: inline-flex;
		align-items: center;
		gap: 5px;
		padding: 2px 9px;
		border-radius: 999px;
		font-size: 11.5px;
		background: var(--fill);
		color: var(--muted);
		white-space: nowrap;
	}

	.as-status-dot {
		width: 6px;
		height: 6px;
		border-radius: 50%;
		background: #94a3b8;
	}

	.as-status-model {
		background: var(--brand-soft);
		color: var(--brand);
	}

	.as-status-model .as-status-dot {
		background: var(--brand);
	}

	.as-status-rule {
		background: #e2e8f0;
		color: #64748b;
	}

	.as-status-down {
		background: var(--red-soft);
		color: #b91c1c;
	}

	.as-status-down .as-status-dot {
		background: #dc2626;
	}

	.as-head-acts {
		display: flex;
		align-items: center;
		gap: 6px;
		flex-shrink: 0;
	}

	.as-head-btn {
		font-size: 13px;
		color: var(--ink-2);
		padding: 4px 10px;
		border-radius: 999px;
		border: 1px solid var(--line);
		cursor: pointer;
	}

	.as-head-btn.active {
		color: var(--brand);
		border-color: var(--brand-line);
		background: var(--brand-soft);
		font-weight: 600;
	}

	.as-list {
		flex: 1;
		min-height: 0;
	}

	.as-tip {
		padding: 30px 0;
		text-align: center;
		color: var(--muted);
		font-size: 13.5px;
	}

	.as-hist {
		padding: 12px 14px;
		border: 1px solid var(--line);
		border-radius: 12px;
		margin-bottom: 10px;
		cursor: pointer;
	}

	.as-hist.active {
		border-color: var(--brand-line);
		background: var(--brand-soft);
	}

	.as-hist-title {
		font-size: 14px;
		font-weight: 600;
		color: var(--ink);
		white-space: nowrap;
		overflow: hidden;
		text-overflow: ellipsis;
	}

	.as-hist-sub {
		font-size: 12px;
		color: var(--muted);
		margin-top: 3px;
	}

	.as-error {
		margin: 20px auto;
		padding: 14px;
		text-align: center;
		font-size: 13.5px;
		color: var(--red);
		background: var(--red-soft);
		border-radius: 12px;
	}

	.as-retry {
		color: var(--brand);
		margin-left: 8px;
		cursor: pointer;
		font-weight: 600;
	}

	.as-welcome {
		padding: 28px 8px 10px;
		text-align: center;
	}

	.as-welcome-title {
		font-size: 16px;
		font-weight: 700;
		color: var(--ink);
		margin-bottom: 8px;
	}

	.as-welcome-text {
		font-size: 13.5px;
		line-height: 1.7;
		color: var(--muted);
		margin-bottom: 16px;
	}

	.as-chips {
		display: flex;
		flex-wrap: wrap;
		justify-content: center;
		gap: 8px;
	}

	.as-chip {
		padding: 7px 13px;
		border-radius: 999px;
		border: 1px solid var(--brand-line);
		background: var(--brand-soft);
		color: var(--brand);
		font-size: 13px;
		cursor: pointer;
	}

	.as-msg {
		display: flex;
		flex-direction: column;
		margin-bottom: 12px;
	}

	.as-msg-ai {
		align-items: flex-start;
	}

	.as-msg-mine {
		align-items: flex-end;
	}

	.as-bubble {
		max-width: 84%;
		padding: 10px 14px;
		border-radius: 16px;
		font-size: 14px;
		line-height: 1.65;
		animation: asBubbleIn 0.22s var(--ease) backwards;
	}

	@keyframes asBubbleIn {
		from {
			opacity: 0;
			transform: translateY(6px) scale(0.98);
		}

		to {
			opacity: 1;
			transform: none;
		}
	}

	.as-msg-ai .as-bubble {
		background: var(--fill);
		border: 1px solid rgba(15, 23, 42, 0.06);
		border-top-left-radius: 4px;
		color: var(--ink);
	}

	.as-msg-mine .as-bubble {
		background: var(--brand-gradient);
		border-bottom-right-radius: 4px;
		color: #fff;
	}

	.as-text {
		white-space: pre-wrap;
		word-break: break-word;
	}

	/* 气泡上面的一行：来源（模型名 / 规则）、查了哪个数据 */
	.as-meta {
		display: flex;
		align-items: center;
		gap: 6px;
		font-size: 11px;
		color: var(--ink-3);
		margin-bottom: 3px;
	}

	.as-src {
		padding: 0 6px;
		border-radius: 4px;
		background: var(--brand-soft);
		color: var(--brand);
		font-size: 10.5px;
		line-height: 1.6;
	}

	.as-src.rule {
		background: #e2e8f0;
		color: #64748b;
	}

	.as-fallback {
		margin-top: 4px;
		max-width: 84%;
		font-size: 11.5px;
		color: var(--muted);
	}

	.as-bubble-typing {
		color: var(--ink-2);
	}

	.as-typing {
		display: flex;
		align-items: center;
	}

	/* 三个点依次跳动：还没开口 */
	.as-dot {
		width: 6px;
		height: 6px;
		border-radius: 50%;
		background: var(--muted);
		margin-right: 5px;
		animation: asTypingBounce 1.1s infinite;
	}

	.as-dot:nth-child(2) {
		animation-delay: 0.15s;
	}

	.as-dot:nth-child(3) {
		animation-delay: 0.3s;
		margin-right: 8px;
	}

	@keyframes asTypingBounce {

		0%,
		60%,
		100% {
			transform: translateY(0);
			opacity: 0.5;
		}

		30% {
			transform: translateY(-4px);
			opacity: 1;
		}
	}

	.as-typing-text {
		font-size: 13px;
		color: var(--muted);
	}

	/* 正在逐字显示时跟在文字后面的光标 */
	.as-caret {
		display: inline-block;
		width: 2px;
		height: 14px;
		background: var(--brand);
		margin-left: 2px;
		vertical-align: -2px;
		animation: asCaretBlink 0.8s steps(1) infinite;
	}

	@keyframes asCaretBlink {
		50% {
			opacity: 0;
		}
	}

	.as-input-row {
		display: flex;
		align-items: center;
		gap: 8px;
		margin-top: 10px;
		flex-shrink: 0;
	}

	.as-input {
		flex: 1;
		min-width: 0;
		height: 40px;
		padding: 0 14px;
		border-radius: 999px;
		border: 1px solid var(--line);
		background: var(--fill);
		color: var(--ink);
		font-size: 14px;
		box-sizing: border-box;
	}

	.as-send {
		height: 40px;
		line-height: 40px;
		padding: 0 18px;
		margin: 0;
		border-radius: 999px;
		font-size: 14px;
		font-weight: 600;
		background: var(--brand-gradient);
		color: #fff;
		opacity: 0.5;
	}

	.as-send.ready {
		opacity: 1;
	}

	.as-send::after {
		border: none;
	}

	.as-foot-note {
		margin-top: 8px;
		text-align: center;
		font-size: 11px;
		color: var(--ink-3);
		flex-shrink: 0;
	}
</style>
