import type { RouteObject } from 'react-router'
import { CrashPage } from './pages/CrashPage'
import { HomePage } from './pages/HomePage'
import { LoginPage } from './pages/LoginPage'
import { NotFoundPage } from './pages/NotFoundPage'
import { RequireLogin } from './session/RequireLogin'
import { SessionGate } from './session/SessionGate'

export const routes: RouteObject[] = [
  {
    errorElement: <CrashPage />,
    children: [
      {
        element: <SessionGate />,
        children: [
          { path: '/login', element: <LoginPage /> },
          { element: <RequireLogin />, children: [{ path: '/', element: <HomePage /> }] },
        ],
      },
      { path: '*', element: <NotFoundPage /> },
    ],
  },
]
