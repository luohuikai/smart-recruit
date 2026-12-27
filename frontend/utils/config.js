// 后端网关地址。
//
// 浏览器（H5）本地开发时连本机的 Spring Cloud Gateway；部署到别的机器，改成对应的 IP 或域名。
//
// 微信小程序有三个硬性要求，上线前必须处理，否则请求一律发不出去：
//   1. 不能访问 127.0.0.1 / localhost，要用公网域名；
//   2. 只能是 HTTPS（wss），并且证书有效；
//   3. 域名必须先在「小程序后台 → 开发管理 → 开发设置 → 服务器域名」的 request 合法域名里登记。
// 所以下面小程序这一行要换成你自己的 HTTPS 域名。完整步骤见 docs/小程序上线准备.md。
function baseUrl() {
	// #ifdef MP-WEIXIN
	return 'https://your-domain.example.com/api'
	// #endif
	// #ifndef MP-WEIXIN
	return 'http://127.0.0.1:8080/api'
	// #endif
}

export const BASE_URL = baseUrl()
