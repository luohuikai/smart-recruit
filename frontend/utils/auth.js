import { request } from './request.js'

export function getUser() {
	return uni.getStorageSync('user') || null
}

export function getToken() {
	return uni.getStorageSync('token') || ''
}

export function setAuth(data) {
	uni.setStorageSync('token', data.token)
	uni.setStorageSync('user', data.user)
	if (data.companyId) {
		uni.setStorageSync('companyId', data.companyId)
	}
}

/** 资料改了之后同步本地缓存的用户信息，其它页面的头部显示随之更新 */
export function updateUser(user) {
	if (user) uni.setStorageSync('user', user)
}

export function clearAuth() {
	uni.removeStorageSync('token')
	uni.removeStorageSync('user')
	uni.removeStorageSync('companyId')
}

export function homeByRole(role) {
	if (role === 'HR') return '/pages/hr/home'
	if (role === 'ADMIN') return '/pages/admin/home'
	return '/pages/seeker/home'
}

/**
 * 页面登录守卫：未登录跳登录页；角色不符跳对应角色首页
 */
export function requireLogin(role) {
	const user = getUser()
	if (!user || !getToken()) {
		uni.reLaunch({ url: '/pages/login/login' })
		return null
	}
	if (role && user.role !== role) {
		uni.reLaunch({ url: homeByRole(user.role) })
		return null
	}
	return user
}

export function doLogout() {
	request({ url: '/user/auth/logout', method: 'POST' }).catch(() => {})
	clearAuth()
	uni.reLaunch({ url: '/pages/login/login' })
}
