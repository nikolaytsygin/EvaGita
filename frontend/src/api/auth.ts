import client, { refreshCsrfToken } from './client'
import axios from 'axios'
import type {
  LoginRequest,
  LoginResponse,
  RegisterRequest,
  User,
  UserProfileRequest,
  ChangePasswordRequest,
} from '../types/auth'

export class LoginApiError extends Error {
  readonly status?: number
  readonly code?: string

  constructor(status?: number, code?: string) {
    super(code ?? 'LOGIN_FAILED')
    this.name = 'LoginApiError'
    this.status = status
    this.code = code
  }
}

export const login = async (
  request: LoginRequest
): Promise<LoginResponse> => {
  try {
    const response = await client.post<LoginResponse>('/auth/login', request)
    return response.data
  } catch (error) {
    if (axios.isAxiosError<{ code?: string }>(error)) {
      throw new LoginApiError(error.response?.status, error.response?.data?.code)
    }
    throw new LoginApiError()
  }
}

export const getCurrentUser = async (): Promise<User> => {
  const response = await client.get<User>('/auth/me')
  return response.data
}

export const logout = async (): Promise<void> => {
  await refreshCsrfToken()
  await client.post('/auth/logout')
}

export const register = async (
  request: RegisterRequest
): Promise<User> => {
  const response = await client.post<User>(
    '/users',
    request
  )

  return response.data
}


export const updateCurrentUser = async (
  request: UserProfileRequest
): Promise<User> => {
  const response = await client.put<User>('/users/me', request)
  return response.data
}

export const changePassword = async (
  request: ChangePasswordRequest
): Promise<void> => {
  await client.put<void>('/users/me/password', request)
}

export async function requestEmailChange(email: string): Promise<void> {
  await client.post('/users/me/email-change', { email })
}

export async function requestEmailVerification(pending = false): Promise<void> {
  await client.post(pending ? '/users/me/pending-email-verification' : '/users/me/email-verification')
}

export async function confirmEmail(token: string): Promise<void> {
  await refreshCsrfToken()
  await client.post('/auth/verify-email', { token })
}

export async function requestPasswordRecovery(email: string, captchaToken?: string): Promise<void> {
  await refreshCsrfToken()
  await client.post('/auth/forgot-password', { email, captchaToken })
}

export async function resetPassword(token: string, password: string, confirmation: string): Promise<void> {
  await refreshCsrfToken()
  await client.post('/auth/reset-password', { token, password, confirmation })
}
