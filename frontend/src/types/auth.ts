export interface User {
  id: number
  username: string
  email: string
  emailVerified?: boolean
  pendingEmail?: string | null
}

export interface LoginRequest {
  email: string
  password: string
  captchaToken?: string
}

export interface RegisterRequest {
  username: string
  email: string
  password: string
}

export type LoginResponse = User


export interface UserProfileRequest {
  username: string
  email: string
}

export interface ChangePasswordRequest {
  currentPassword: string
  newPassword: string
}


export interface AuthContextValue {
  user: User | null
  isAuthenticated: boolean
  isLoading: boolean
  updateUser: (user: User) => void
  login: (email: string, password: string, captchaToken?: string) => Promise<void>
  register: (
    username: string,
    email: string,
    password: string
  ) => Promise<void>
  logout: () => Promise<void>
}
