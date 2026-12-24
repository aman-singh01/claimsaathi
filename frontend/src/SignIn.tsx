import { useMutation } from '@tanstack/react-query'
import { useState } from 'react'
import { Link, useNavigate } from 'react-router'
import { signIn } from './api'
import { useSettings, useSwitchUser } from './session'

export function SignIn() {
  const [creating, setCreating] = useState(false)
  const navigate = useNavigate()
  const switchUser = useSwitchUser()
  const settings = useSettings()
  const enter = useMutation({
    mutationFn: (form: FormData) =>
      signIn(creating ? 'register' : 'login', String(form.get('email')), String(form.get('password'))),
    onSuccess: async () => {
      await switchUser()
      navigate('/claims')
    },
  })
  if (settings.data?.uploadsEnabled === false) {
    return (
      <main className="narrow">
        <h1>This demo has no accounts</h1>
        <p>The public demo works with the sample claim only, so nobody uploads real medical documents here.</p>
        <Link to="/">Go to the start page</Link>
      </main>
    )
  }
  return (
    <main className="narrow">
      <h1>{creating ? 'Create an account' : 'Sign in'}</h1>
      <p>Your claims are private to your account.</p>
      <form className="stack" onSubmit={(e) => { e.preventDefault(); enter.mutate(new FormData(e.currentTarget)) }}>
        <label>
          Email
          <input name="email" type="email" autoComplete="username" required maxLength={254} />
        </label>
        <label>
          Password
          <input name="password" type="password" autoComplete={creating ? 'new-password' : 'current-password'} required
            minLength={creating ? 12 : undefined} maxLength={72} aria-describedby={creating ? 'password-rule' : undefined} />
          {creating && <small id="password-rule">At least 12 characters</small>}
        </label>
        {enter.isError && <p role="alert" className="error">{enter.error.message}</p>}
        <button className="primary" disabled={enter.isPending}>{creating ? 'Create account' : 'Sign in'}</button>
      </form>
      <button className="link" onClick={() => { setCreating(!creating); enter.reset() }}>
        {creating ? 'I already have an account' : 'Create an account instead'}
      </button>
    </main>
  )
}
