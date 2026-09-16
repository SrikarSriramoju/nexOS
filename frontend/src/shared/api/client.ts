import { useAuthStore } from '@/stores/authStore'

export class ApiError extends Error {
  constructor(
    message: string,
    public status: number
  ) {
    super(message)
    this.name = 'ApiError'
  }
}

async function request<T>(
  path: string,
  options: RequestInit = {}
): Promise<T> {
  const accessToken = useAuthStore.getState().getAccessToken()
  const isFormData = options.body instanceof FormData
  let headers: Record<string, string> = isFormData
    ? {}
    : { 'Content-Type': 'application/json' }
  headers = { ...headers, ...(options.headers as Record<string, string> || {}) }

  if (accessToken && !headers.Authorization) {
    headers.Authorization = `Bearer ${accessToken}`
  }

  const response = await fetch(path, {
    ...options,
    headers,
    credentials: 'include',
  })

  if (!response.ok) {
    const body = await response.json().catch(() => ({ error: response.statusText }))
    throw new ApiError(body.message || body.error || 'Request failed', response.status)
  }

  return response.json()
}

async function requestBlob(path: string): Promise<Blob> {
  const accessToken = useAuthStore.getState().getAccessToken()
  const headers: Record<string, string> = {}

  if (accessToken) {
    headers.Authorization = `Bearer ${accessToken}`
  }

  const response = await fetch(path, {
    method: 'GET',
    headers,
    credentials: 'include',
  })

  if (!response.ok) {
    const body = await response.json().catch(() => ({ error: response.statusText }))
    throw new ApiError(body.message || body.error || 'Request failed', response.status)
  }

  return response.blob()
}

export const apiClient = {
  get: <T>(path: string) => request<T>(path),
  getWithToken: <T>(path: string, accessToken: string) =>
    request<T>(path, { headers: { Authorization: `Bearer ${accessToken}` } }),
  post: <T>(path: string, body?: unknown) =>
    request<T>(path, {
      method: 'POST',
      body:
        body instanceof FormData
          ? body
          : body === undefined
            ? undefined
            : JSON.stringify(body),
    }),
  put: <T>(path: string, body?: unknown) =>
    request<T>(path, { method: 'PUT', body: body ? JSON.stringify(body) : undefined }),
  delete: <T>(path: string, body?: unknown) =>
    request<T>(path, {
      method: 'DELETE',
      body: body instanceof FormData ? body : body ? JSON.stringify(body) : undefined,
      headers: body instanceof FormData ? {} : body ? { 'Content-Type': 'application/json' } : {},
    }),
  patch: <T>(path: string, body?: unknown) =>
    request<T>(path, { method: 'PATCH', body: body ? JSON.stringify(body) : undefined }),
  getBlob: requestBlob,
}
