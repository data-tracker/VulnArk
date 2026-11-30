import request from './request'
import type { LoginRequest, LoginResponse, RegisterRequest, User } from '@/types/auth'

// 登录
export const login = async (data: LoginRequest): Promise<LoginResponse> => {
  return request.post('/auth/login', data)
}

// 注册
export const register = async (data: RegisterRequest): Promise<void> => {
  return request.post('/auth/register', data)
}

// 查询是否开放公开注册
export const getRegisterStatus = async (): Promise<{ registerEnabled: boolean }> => {
  return request.get('/auth/register-status')
}

// 获取当前用户信息
export const getCurrentUser = async (): Promise<User> => {
  return request.get('/auth/me')
}

// 登出
export const logout = async (): Promise<void> => {
  return request.post('/auth/logout')
} 
// 更新本人资料（个人设置）
export const updateOwnProfile = async (data: {
  fullName?: string
  email?: string
  phone?: string
}): Promise<User> => {
  return request.put('/auth/profile', data)
}

// 修改本人密码（需旧密码）
export const changeOwnPassword = async (data: {
  oldPassword: string
  newPassword: string
}): Promise<void> => {
  return request.put('/auth/profile/password', data)
}
