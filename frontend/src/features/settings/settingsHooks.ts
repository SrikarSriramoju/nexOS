import { useQuery } from '@tanstack/react-query'
import { settingsApi } from '@/shared/api/settings'

export function useUserProfile() {
  return useQuery({ queryKey: ['settings', 'user'], queryFn: settingsApi.user })
}
