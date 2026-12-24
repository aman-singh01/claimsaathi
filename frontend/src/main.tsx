import '@fontsource-variable/anek-latin/wdth.css'
import './styles.css'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { BrowserRouter, Link, Route, Routes } from 'react-router'
import { ApiError } from './api'
import { CasePage } from './CasePage'
import { Claims } from './Claims'
import { Home } from './Home'
import { LetterPage } from './LetterPage'
import { PolicyPage } from './PolicyPage'
import { SignIn } from './SignIn'
import { TopBar } from './TopBar'

const client = new QueryClient({
  defaultOptions: {
    queries: {
      refetchOnWindowFocus: false,
      // A 4xx answer will not change by asking again
      retry: (failures, error) => failures < 2 && !(error instanceof ApiError && error.status < 500),
    },
  },
})

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <QueryClientProvider client={client}>
      <BrowserRouter>
        <TopBar />
        <Routes>
          <Route path="/" element={<Home />} />
          <Route path="/sign-in" element={<SignIn />} />
          <Route path="/claims" element={<Claims />} />
          <Route path="/cases/:id" element={<CasePage />} />
          <Route path="/cases/:id/letter" element={<LetterPage />} />
          <Route path="/cases/:id/policy" element={<PolicyPage />} />
          <Route path="*" element={<main className="narrow"><h1>There is no page here</h1><Link to="/">Go to the start page</Link></main>} />
        </Routes>
      </BrowserRouter>
    </QueryClientProvider>
  </StrictMode>,
)
