<template>
	<view class="chat-page">
		<!-- 岗位和进度 -->
		<view class="chat-header">
			<view class="row between">
				<view class="flex1">
					<view class="job-title">{{ application.jobTitle || '文字面试' }}</view>
					<!-- 没有企业名时写明是谁在主持：大模型 / 本地规则 / 还不知道 -->
					<view class="muted">{{ application.companyName || aiTitle(chatSource, '面试官') }}</view>
				</view>
				<text v-if="chat && chat.status === 'ACTIVE'" class="tag tag-green tag-dot chat-status">进行中</text>
				<text v-else-if="chat && chat.status === 'FINISHED'" class="tag tag-gray chat-status">已结束</text>
			</view>
			<view class="row between" style="margin-top: 10px">
				<view class="chat-progress">{{ headLine }}</view>
				<button v-if="chat && chat.status === 'ACTIVE'" class="btn btn-small btn-ghost" :disabled="typing" @click="finish">结束面试</button>
			</view>
			<!-- 题目进度：每一格是一道题，走过去的填满，停在中间的是当前这道 -->
			<view class="q-dots" v-if="chat && chat.questionCount">
				<view class="q-dot" v-for="n in chat.questionCount" :key="n" :class="dotClass(n)"></view>
			</view>
		</view>

		<!-- 对话：面试官在左，自己的回答在右 -->
		<scroll-view class="chat-body" scroll-y :scroll-into-view="anchor">
			<!-- 还没有记录时：先加载，再由面试官说开场白（下面的对话区里边生成边显示）；失败了可以重试 -->
			<view v-if="loading && !chat" class="empty">
				<view class="empty-ico">⏳</view>
				<view class="empty-title">正在加载面试记录…</view>
			</view>
			<view v-else-if="loadError && !chat" class="empty">
				<view class="empty-ico">⚠️</view>
				<view class="empty-title">面试没能开始</view>
				<view class="empty-desc">{{ loadError }}</view>
				<button class="btn btn-small btn-plain" @click="load">重试</button>
			</view>
			<view class="msg" :class="m.role === 'CANDIDATE' ? 'msg-mine' : 'msg-ai'" v-for="m in shownMessages" :key="m.id" :id="'m' + m.id">
				<view v-if="m.role === 'SYSTEM'" class="msg-note">{{ m.content }}</view>
				<template v-else>
					<view class="chat-avatar" v-if="m.role === 'INTERVIEWER'" :class="{ 'chat-avatar-rule': chatSource === 'RULE' }">🤖</view>
					<view class="bubble" :class="{ 'bubble-still': quiet[m.id] }">
						<!-- 这句话是大模型写的还是模板话术：模板话术标“规则”，和标题里的来源一致 -->
						<view class="bubble-meta" v-if="m.role === 'INTERVIEWER'">{{ chatMeta(m) }}<text class="src-tag" v-if="m.source === 'RULE'">规则</text></view>
						<text class="pre-wrap">{{ m.content }}</text><text v-if="m.streaming" class="caret"></text>
					</view>
					<view class="chat-avatar chat-avatar-me" v-if="m.role === 'CANDIDATE'">👤</view>
				</template>
			</view>
			<!-- 刚发出去的回答先出现在右边；面试官在想下一句的时候它一直在，等记录回来再换成落库的那条 -->
			<view class="msg msg-mine" v-for="m in pending" :key="m.id" :id="'p' + m.id">
				<view class="bubble"><text class="pre-wrap">{{ m.content }}</text></view>
				<view class="chat-avatar chat-avatar-me">👤</view>
			</view>
			<!-- 面试官在想下一句：还没开口时是三个跳动的点，开口了就边生成边显示 -->
			<view class="msg msg-ai" id="typing" v-if="typing">
				<view class="chat-avatar" :class="{ 'chat-avatar-rule': chatSource === 'RULE' }">🤖</view>
				<view class="bubble bubble-typing">
					<view v-if="partial">
						<text class="pre-wrap">{{ partial }}</text><text class="caret"></text>
					</view>
					<view v-else class="typing-row">
						<view class="typing-dot"></view>
						<view class="typing-dot"></view>
						<view class="typing-dot"></view>
						<text class="typing-text">面试官正在思考…</text>
					</view>
				</view>
			</view>
			<!-- 结束后的提示：还没点“完成面试”时告诉候选人投递进度会怎么变 -->
			<view class="finish-note" v-if="chat && chat.status === 'FINISHED'" :class="{ 'finish-note-done': completed }" id="finished">
				<view class="finish-ico">{{ completed ? '✅' : '🎉' }}</view>
				<view class="finish-text">
					<view class="finish-title">{{ completed ? '面试已完成' : '本轮面试已结束' }}</view>
					<view class="finish-desc">{{ completed ? '你的投递进度已更新为「面试中」，HR 可以看到这次的问答记录。' : '点下面的「完成面试」，这条投递的进度会更新为「面试中」。' }}</view>
				</view>
			</view>
		</scroll-view>

		<!-- 底部：作答 / 完成面试 -->
		<view class="chat-footer" v-if="chat && chat.status === 'ACTIVE'">
			<view class="chat-field-box">
				<textarea class="chat-field" v-model="draft" :disabled="typing" :maxlength="1000" placeholder="请结合自己的真实经历作答" />
				<view class="row between" style="margin-top: 4px">
					<text class="tiny">回答越具体，面试评价越有依据</text>
					<text class="tiny">{{ draft.length }} / 1000</text>
				</view>
			</view>
			<button class="btn btn-small chat-send" :disabled="typing || !draft.trim()" @click="send">发送</button>
		</view>
		<view class="chat-footer chat-footer-end" v-else-if="chat && chat.status === 'FINISHED'">
			<button v-if="completed" class="btn btn-plain" @click="goApplications">查看我的投递</button>
			<button v-else class="btn" :disabled="completing" :loading="completing" @click="complete">完成面试</button>
			<button class="btn btn-ghost" :disabled="completing" @click="restart">重新面试</button>
		</view>
	</view>
</template>

<script>
	import { get, getSilent, post, AI_TIMEOUT } from '../../utils/request.js'
	import { requireLogin } from '../../utils/auth.js'
	import { aiTitle, chatMeta, chatCompleted } from '../../utils/format.js'

	// 面试官的话全部放出来之后的 reveal 取值（不用 Infinity：小程序端的数据要能序列化）
	const FULL = 1e9
	// 等面试官回话时，多久取一次“到目前为止已经说出来的部分”
	const STREAM_INTERVAL = 350

	export default {
		data() {
			return {
				id: null,
				application: {},
				chat: null,
				// 面试记录还没返回
				loading: false,
				starting: false,
				// 面试记录或第一题没拿到时的提示，页面中间给出“重试”
				loadError: '',
				// 面试官在想下一句
				typing: false,
				// 面试官已经说出来的部分（流式），没开口时为空串
				partial: '',
				draft: '',
				// 刚点发送、还没落库的回答：先显示出来
				pending: [],
				pendingSeq: 0,
				// 这些消息落库回来时不重播“冒出来”的动画（刚发的那条回答已经在页面上了）
				quiet: {},
				// 面试官最后一句话放到了第几个字，见 shownMessages
				reveal: FULL,
				// scroll-view 滚到哪条消息
				anchor: '',
				streamTimer: null,
				revealTimer: null,
				completing: false
			}
		},
		computed: {
			messages() {
				return this.chat && this.chat.messages ? this.chat.messages : []
			},
			// 面试官最后一句话正在逐字显示时，只给出已经放出来的部分
			shownMessages() {
				const list = this.messages
				if (!list.length) return list
				const last = list[list.length - 1]
				if (last.role !== 'INTERVIEWER' || this.reveal >= (last.content || '').length) return list
				return list.slice(0, -1).concat([Object.assign({}, last, {
					content: (last.content || '').slice(0, this.reveal),
					streaming: true
				})])
			},
			// 这一轮是谁在主持：大模型还是模板话术，标题里写明
			chatSource() {
				return this.chat ? this.chat.source : ''
			},
			// 面试结束后点过“完成面试”，这条投递已经进入“面试中”
			completed() {
				return chatCompleted(this.chat ? this.chat.applicationStatus : '')
			},
			// “第 2 / 5 题，已追问 1 次”；结束后写成作答到了第几题
			progressText() {
				const chat = this.chat
				if (!chat || !chat.questionCount) return ''
				const reached = Math.min(chat.current || 0, chat.questionCount)
				if (chat.status === 'FINISHED') {
					return '作答到第 ' + reached + ' / ' + chat.questionCount + ' 题，共发言 ' + chat.turns + ' 次'
				}
				return '第 ' + reached + ' / ' + chat.questionCount + ' 题' + (chat.probes ? '，已追问 ' + chat.probes + ' 次' : '')
			},
			// 头部第二行：有记录时写是谁在主持、走到第几题；还没有记录时写现在正在做什么
			headLine() {
				if (this.chat) return aiTitle(this.chatSource, '文字面试') + (this.progressText ? '：' + this.progressText : '')
				if (this.starting) return '面试官正在准备开场白…'
				if (this.loading) return '正在加载面试记录…'
				return this.loadError ? '面试还没开始' : '文字面试'
			}
		},
		onLoad(options) {
			this.id = options.id
		},
		onShow() {
			if (!requireLogin('SEEKER')) return
			this.load()
		},
		onUnload() {
			this.stopWaiting()
		},
		methods: {
			aiTitle,
			chatMeta,
			dotClass(n) {
				const chat = this.chat
				if (!chat) return ''
				const reached = Math.min(chat.current || 0, chat.questionCount)
				if (n < reached || (chat.status === 'FINISHED' && n <= reached)) return 'done'
				if (n === reached) return chat.status === 'FINISHED' ? 'done' : 'current'
				return ''
			},
			// 先看这条投递的面试记录：没开始就自动开始，没结束就接着上次，已结束的先给看记录
			load() {
				this.loadError = ''
				// 已有记录时回到这个页面会再刷新一次，不让对话区闪一下“正在加载”
				this.loading = !this.chat
				get('/biz/applications/my').then(list => {
					this.application = (list || []).find(item => item.id === Number(this.id)) || {}
				}).catch(() => {})
				return get('/biz/interviews/chat/records', { applicationId: this.id }).then(chat => {
					this.loading = false
					if (!chat) {
						this.loadError = '面试记录没能加载出来，请重试'
						return
					}
					if (chat.status === 'NONE') {
						return this.start()
					}
					// 正在等面试官回话时，这份记录可能比页面上的旧（刚发的回答和回复还没落库），不往回退
					if (!this.isOlder(chat)) this.apply(chat)
				}).catch(() => {
					this.loading = false
					this.loadError = '面试记录没能加载出来，请检查网络后重试'
				})
			},
			// records 接口回来的这份记录是否比页面上已有的旧（最后一条消息的编号更小）
			isOlder(incoming) {
				if (!this.chat || !incoming) return false
				const lastId = chat => {
					const list = chat && chat.messages ? chat.messages : []
					return list.length ? Number(list[list.length - 1].id) : 0
				}
				return lastId(incoming) < lastId(this.chat)
			},
			// 开始面试：开场白也是面试官流式说的，等的时候和“发送”一样边生成边显示
			start() {
				this.starting = true
				this.loadError = ''
				this.typing = true
				this.partial = ''
				this.reveal = FULL
				this.$nextTick(() => {
					this.anchor = 'typing'
				})
				this.startStreamPolling()
				const shown = () => this.partial
				return post('/biz/interviews/chat/start', { applicationId: Number(this.id) }, { timeout: AI_TIMEOUT }).then(chat => {
					const streamed = shown()
					this.stopWaiting()
					this.starting = false
					this.partial = ''
					this.apply(chat, streamed)
				}).catch(() => {
					this.stopWaiting()
					this.starting = false
					this.partial = ''
					// 还没有任何记录可看时，页面中间留一个重试的入口
					if (!this.chat) this.loadError = '开场白没能生成出来，请重试'
				})
			},
			// 换了一份记录就滚到最新一句。streamedFrom 是这句话在生成过程中已经显示过的字数，接着往下放
			apply(chat, streamedFrom) {
				this.chat = chat
				const list = this.messages
				if (!list.length) return
				const last = list[list.length - 1]
				this.anchor = 'm' + last.id
				if (streamedFrom != null && last.role === 'INTERVIEWER') this.revealReply(last, streamedFrom)
			},
			// 发送：回答先出现在右边，再去等面试官的下一句
			send() {
				const content = this.draft.trim()
				if (!content || this.typing) return
				const pending = { id: 'p' + (++this.pendingSeq), content }
				this.typing = true
				this.partial = ''
				this.reveal = FULL
				this.quiet = {}
				this.draft = ''
				this.pending = [pending]
				this.anchor = 'p' + pending.id
				this.$nextTick(() => {
					this.anchor = 'typing'
				})
				this.startStreamPolling()
				const shown = () => this.partial
				post('/biz/interviews/chat/send', { applicationId: Number(this.id), content }, { timeout: AI_TIMEOUT }).then(chat => {
					const streamed = shown()
					this.stopWaiting()
					// 刚才先显示的那条回答换成落库的这条时，不再播一次冒出来的动画
					const mine = (chat && chat.messages ? chat.messages : []).find(m => m.role === 'CANDIDATE' && m.content === content)
					if (mine) this.quiet = { [mine.id]: true }
					this.pending = []
					this.partial = ''
					this.apply(chat, streamed)
				}).catch(() => {
					// 面试官没回复时后端什么都没存：撤回先显示的那条，内容放回输入框，可以直接重发
					this.stopWaiting()
					this.pending = []
					this.partial = ''
					this.draft = content
				})
			},
			// 等面试官回话期间，每隔一会儿取一次它已经说出来的部分；一次回来后再排下一次，不会越排越多
			startStreamPolling() {
				// 只清掉之前排的计时器，不能动 typing：send 刚把它置真，表示“面试官在想了”
				this.clearWaits()
				const tick = () => {
					if (!this.typing) return
					getSilent('/biz/interviews/chat/streaming', { applicationId: this.id }).then(s => {
						if (this.typing && s && s.phase === 'speaking' && s.partial) this.partial = s.partial
					}).catch(() => {}).then(() => {
						if (this.typing) this.streamTimer = setTimeout(tick, STREAM_INTERVAL)
					})
				}
				this.streamTimer = setTimeout(tick, STREAM_INTERVAL)
			},
			// 面试官的最后一句话逐字放出来。生成过程中已经显示过的开头不再重放，从它之后接着放；
			// 不管多长，大约一秒多放完
			revealReply(last, streamedFrom) {
				const full = last.content || ''
				let from = 0
				const shown = (streamedFrom || '').trim()
				if (shown && full.startsWith(shown)) from = Math.min(shown.length, full.length)
				if (from >= full.length) {
					this.reveal = FULL
					return
				}
				clearInterval(this.revealTimer)
				this.reveal = from
				const step = Math.max(1, Math.ceil((full.length - from) / 40))
				this.revealTimer = setInterval(() => {
					this.reveal += step
					if (this.reveal >= full.length) {
						clearInterval(this.revealTimer)
						this.reveal = FULL
					}
				}, 30)
			},
			stopWaiting() {
				this.clearWaits()
				this.typing = false
			},
			// 清掉等面试官回话时排的计时器（取流式的、逐字显示的）
			clearWaits() {
				clearTimeout(this.streamTimer)
				clearInterval(this.revealTimer)
				this.streamTimer = null
				this.revealTimer = null
			},
			// 面试结束后点一下：这条投递进入「面试中」，“我的投递”里的进度条随之更新
			complete() {
				if (this.completing) return
				this.completing = true
				post('/biz/interviews/chat/complete', { applicationId: Number(this.id) }).then(chat => {
					this.completing = false
					if (chat) this.apply(chat)
					this.anchor = 'finished'
					uni.showModal({
						title: '面试已完成',
						content: '这条投递的进度已更新为「面试中」，HR 会收到提醒并查看你的问答记录。',
						confirmText: '查看我的投递',
						cancelText: '留在这里',
						success: (r) => {
							if (r.confirm) this.goApplications()
						}
					})
				}).catch(() => {
					this.completing = false
				})
			},
			// “我的投递”通常就是上一页：退回去时它会自己刷新进度条
			goApplications() {
				const pages = getCurrentPages()
				const prev = pages.length > 1 ? pages[pages.length - 2] : null
				if (prev && String(prev.route || '').indexOf('pages/seeker/applications') >= 0) return uni.navigateBack()
				uni.navigateTo({ url: '/pages/seeker/applications' })
			},
			finish() {
				uni.showModal({
					title: '结束面试',
					content: '确定现在结束吗？已经回答的部分会保留，HR 可以看到。',
					success: (r) => {
						if (r.confirm) {
							post('/biz/interviews/chat/finish', { applicationId: Number(this.id) }).then(chat => {
								this.apply(chat)
							}).catch(() => {})
						}
					}
				})
			},
			restart() {
				uni.showModal({
					title: '重新面试',
					content: '将开始新的一轮面试，从第一题重新问起。',
					success: (r) => {
						if (r.confirm) this.start()
					}
				})
			}
		}
	}
</script>

<style>
	/* 聊天页占满一屏：上下两块固定，中间的对话区滚动 */
	.chat-page {
		display: flex;
		flex-direction: column;
		height: 100vh;
		width: 100%;
		max-width: 900px;
		margin: 0 auto;
		padding: 12px 16px;
		box-sizing: border-box;
	}

	/* #ifdef H5 */
	.chat-page {
		/* 浏览器里页面从导航栏下面开始，导航栏的高度由 uni-app 用这个变量给出 */
		height: calc(100vh - var(--window-top) - var(--window-bottom));
	}
	/* #endif */

	.chat-header {
		background: #fff;
		border: 1px solid rgba(15, 23, 42, 0.05);
		border-radius: 16px;
		padding: 14px 16px;
		margin-bottom: 10px;
		box-shadow: var(--shadow-sm);
		flex-shrink: 0;
	}

	.chat-status {
		margin: 0 0 0 8px;
		flex-shrink: 0;
	}

		.chat-progress {
		flex: 1;
		min-width: 0;
		font-size: 13px;
		color: var(--ink-2);
		line-height: 1.5;
	}

	/* 进度文字可能换行，右边的按钮不被挤窄、文字不折行 */
	.chat-header .btn {
		flex-shrink: 0;
		white-space: nowrap;
		margin: 0 0 0 10px;
	}

	/* 题目进度格 */
	.q-dots {
		display: flex;
		gap: 6px;
		margin-top: 12px;
	}

	.q-dot {
		flex: 1;
		height: 6px;
		border-radius: 999px;
		background: #eef1f6;
		transition: background 0.3s var(--ease);
	}

	.q-dot.done {
		background: var(--brand);
	}

	.q-dot.current {
		background: var(--brand-soft-2);
		box-shadow: inset 0 0 0 1px var(--brand);
	}

	.chat-body {
		flex: 1;
		/* flex 子项默认不会缩到内容以下，高度写死为 0 才能把多余的空间让给滚动区 */
		height: 0;
		min-height: 0;
		padding: 4px 2px;
	}

	.msg {
		display: flex;
		align-items: flex-end;
		margin-bottom: 14px;
	}

	.msg-ai {
		justify-content: flex-start;
	}

	.msg-mine {
		justify-content: flex-end;
	}

	.chat-avatar {
		width: 34px;
		height: 34px;
		border-radius: 12px;
		background: var(--brand-gradient);
		display: flex;
		align-items: center;
		justify-content: center;
		font-size: 17px;
		flex-shrink: 0;
		margin-right: 8px;
		box-shadow: 0 6px 14px -6px rgba(79, 70, 229, 0.5);
	}

	/* 模板话术主持的面试：头像用灰色，和标题里的“文字面试（本地规则）”一致 */
	.chat-avatar-rule {
		background: #94a3b8;
		box-shadow: none;
	}

	.chat-avatar-me {
		background: #e0e7ff;
		margin: 0 0 0 8px;
		box-shadow: none;
	}

	.bubble {
		max-width: 76%;
		padding: 10px 14px;
		border-radius: 16px;
		font-size: 14px;
		line-height: 1.65;
		animation: bubbleIn 0.22s var(--ease) backwards;
	}

	@keyframes bubbleIn {
		from {
			opacity: 0;
			transform: translateY(6px) scale(0.98);
		}

		to {
			opacity: 1;
			transform: none;
		}
	}

	/* 刚发的那条回答换成落库的记录时不重播动画，否则会闪一下 */
	.bubble-still {
		animation: none;
	}

	.msg-ai .bubble {
		background: #fff;
		border: 1px solid rgba(15, 23, 42, 0.06);
		border-top-left-radius: 4px;
		color: var(--ink);
		box-shadow: var(--shadow-sm);
	}

	.msg-mine .bubble {
		background: var(--brand-gradient);
		border-bottom-right-radius: 4px;
		color: #fff;
	}

	.bubble-meta {
		font-size: 11.5px;
		color: var(--muted);
		margin-bottom: 2px;
	}

	/* 模板话术的“规则”小标：跟在“第 2 题 · 追问”后面 */
	.src-tag {
		display: inline-block;
		margin-left: 6px;
		padding: 0 6px;
		border-radius: 4px;
		background: #e2e8f0;
		color: #64748b;
		font-size: 10.5px;
		line-height: 1.6;
	}

	.bubble-typing {
		color: var(--ink-2);
	}

	.typing-row {
		display: flex;
		align-items: center;
	}

	/* 三个点依次跳动：面试官还没开口 */
	.typing-dot {
		width: 6px;
		height: 6px;
		border-radius: 50%;
		background: var(--muted);
		margin-right: 5px;
		animation: typingBounce 1.1s infinite;
	}

	.typing-dot:nth-child(2) {
		animation-delay: 0.15s;
	}

	.typing-dot:nth-child(3) {
		animation-delay: 0.3s;
		margin-right: 8px;
	}

	@keyframes typingBounce {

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

	.typing-text {
		font-size: 13px;
		color: var(--muted);
	}

	/* 正在逐字显示时跟在文字后面的光标 */
	.caret {
		display: inline-block;
		width: 2px;
		height: 14px;
		background: var(--brand);
		margin-left: 2px;
		vertical-align: -2px;
		animation: caretBlink 0.8s steps(1) infinite;
	}

	@keyframes caretBlink {
		50% {
			opacity: 0;
		}
	}

	.msg-note {
		width: 100%;
		text-align: center;
		color: var(--ink-3);
		font-size: 12px;
		background: var(--fill);
		border: 1px solid #eef1f6;
		border-radius: 999px;
		padding: 4px 14px;
		box-sizing: border-box;
	}

	/* 面试结束后的提示条：提醒点“完成面试”；点过之后变成绿色 */
	.finish-note {
		display: flex;
		align-items: center;
		gap: 10px;
		padding: 12px 14px;
		margin: 4px 0 14px;
		border-radius: 14px;
		background: linear-gradient(135deg, #eef2ff 0%, #f5f3ff 100%);
		border: 1px solid var(--brand-soft-2);
		animation: bubbleIn 0.25s var(--ease) backwards;
	}

	.finish-note-done {
		background: var(--green-soft);
		border-color: #d1fae5;
	}

	.finish-ico {
		font-size: 22px;
		flex-shrink: 0;
	}

	.finish-title {
		font-size: 14px;
		font-weight: 700;
		color: var(--ink);
	}

	.finish-desc {
		font-size: 12px;
		color: var(--ink-3);
		margin-top: 2px;
		line-height: 1.6;
	}

	.chat-footer {
		display: flex;
		align-items: center;
		gap: 10px;
		background: #fff;
		border: 1px solid rgba(15, 23, 42, 0.05);
		border-radius: 16px;
		padding: 10px;
		margin-top: 10px;
		box-shadow: var(--shadow-sm);
		flex-shrink: 0;
	}

	.chat-footer-end {
		justify-content: center;
	}

	.chat-field-box {
		flex: 1;
		min-width: 0;
		background: var(--fill);
		border: 1px solid var(--line);
		border-radius: 12px;
		padding: 8px 12px;
	}

	.chat-field {
		width: 100%;
		height: 44px;
		font-size: 14px;
		line-height: 1.5;
	}

	.chat-send {
		margin-left: 10px;
		flex-shrink: 0;
	}
</style>
