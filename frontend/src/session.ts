import { useQuery, useQueryClient } from '@tanstack/react-query'
import { getSession, getSettings } from './api'

const KEY = ['session']

export const useSession = () => useQuery({ queryKey: KEY, queryFn: getSession, staleTime: Infinity })

/** What this server offers: the public demo has no accounts or uploads. */
export const useSettings = () => useQuery({ queryKey: ['settings'], queryFn: getSettings, staleTime: Infinity })

/** Call after signing in or out, so nothing of the previous user stays on screen. */
export function useSwitchUser() {
  const client = useQueryClient()
  return async () => {
    client.removeQueries({ predicate: (query) => query.queryKey[0] !== KEY[0] && query.queryKey[0] !== 'settings' })
    await client.refetchQueries({ queryKey: KEY })
  }
}
