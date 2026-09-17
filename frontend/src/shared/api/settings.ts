import { apiClient } from './client'
import type { User } from '@/stores/authStore'

export interface UpdateUserSettingsRequest {
  username?: string
  currentPassword?: string
  newPassword?: string
}

export const settingsApi = {
  user: () => apiClient.get<User>('/api/settings/user'),
  updateUser: (body: UpdateUserSettingsRequest) =>
    apiClient.put<{ message: string }>('/api/settings/user', body),
}
