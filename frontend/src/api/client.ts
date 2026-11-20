import axios from 'axios'

const client = axios.create({
  baseURL: '/api',
  withCredentials: true,
  withXSRFToken: true,
  xsrfCookieName: 'XSRF-TOKEN',
  xsrfHeaderName: 'X-XSRF-TOKEN',
  headers: { 'Content-Type': 'application/json' },
})

let csrfToken: string | null = null

export const refreshCsrfToken = async (): Promise<string> => {
  const response = await client.get<{ token: string }>('/auth/csrf')
  csrfToken = response.data.token
  return csrfToken
}

client.interceptors.request.use(async (config) => {
  const method = config.method?.toUpperCase()
  if (method && !['GET', 'HEAD', 'OPTIONS'].includes(method) && !csrfToken && config.url !== '/auth/csrf') {
    await refreshCsrfToken()
  }
  if (csrfToken && method && !['GET', 'HEAD', 'OPTIONS'].includes(method)) {
    config.headers['X-XSRF-TOKEN'] = csrfToken
  }
  return config
})

export const clearCsrfToken = () => { csrfToken = null }

export default client
