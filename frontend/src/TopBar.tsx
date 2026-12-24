import { useMutation } from '@tanstack/react-query'
import { Link, useNavigate } from 'react-router'
import { signOut } from './api'
import { useSession, useSettings, useSwitchUser } from './session'

export function TopBar() {
  const session = useSession()
  const settings = useSettings()
  const navigate = useNavigate()
  const switchUser = useSwitchUser()
  const leave = useMutation({
    mutationFn: signOut,
    onSuccess: async () => {
      navigate('/')
      await switchUser()
    },
  })
  return (
    <header className="top">
      <Link to="/" className="brand">ClaimSaathi</Link>
      <nav>
        {settings.data?.sourceUrl && <a href={settings.data.sourceUrl}>Source code</a>}
        {session.data === 'USER' ? (
          <>
            <Link to="/claims">Your claims</Link>
            <button className="link" onClick={() => leave.mutate()} disabled={leave.isPending}>Sign out</button>
          </>
        ) : !session.isPending && settings.data?.uploadsEnabled && <Link to="/sign-in">Sign in</Link>}
      </nav>
    </header>
  )
}
