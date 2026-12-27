import type { RouteObject } from 'react-router'
import { CrashPage } from './pages/CrashPage'
import { HomePage } from './pages/HomePage'
import { LoadingPage } from './pages/LoadingPage'
import { LoginPage } from './pages/LoginPage'
import { NotFoundPage } from './pages/NotFoundPage'
import { AfterPaymentPage } from './payments/AfterPaymentPage'
import { AfterSigningPage } from './documents/AfterSigningPage'
import { PolicyPage } from './policies/PolicyPage'
import { RefundPage } from './refunds/RefundPage'
import { BrokerOnly } from './session/BrokerOnly'
import { RequireLogin } from './session/RequireLogin'
import { SessionGate } from './session/SessionGate'

// Only brokers need these pages, and the first one brings the largest inputs with it.
const newPolicyPage = async () => ({ Component: (await import('./policies/NewPolicyPage')).NewPolicyPage })
const activityPage = async () => ({ Component: (await import('./activity/ActivityPage')).ActivityPage })
const reconciliationPage = async () => ({
  Component: (await import('./reconciliation/ReconciliationPage')).ReconciliationPage,
})

export const routes: RouteObject[] = [
  {
    errorElement: <CrashPage />,
    hydrateFallbackElement: <LoadingPage />,
    children: [
      {
        element: <SessionGate />,
        children: [
          { path: '/login', element: <LoginPage /> },
          {
            element: <RequireLogin />,
            children: [
              { path: '/', element: <HomePage /> },
              {
                element: <BrokerOnly />,
                children: [
                  { path: '/policies/new', lazy: newPolicyPage },
                  { path: '/activity', lazy: activityPage },
                  { path: '/reconciliation', lazy: reconciliationPage },
                ],
              },
              { path: '/policies/:id', element: <PolicyPage /> },
              { path: '/documents/:id/signed', element: <AfterSigningPage /> },
              { path: '/payments/:id', element: <AfterPaymentPage /> },
              { path: '/refunds/:id', element: <RefundPage /> },
            ],
          },
        ],
      },
      { path: '*', element: <NotFoundPage /> },
    ],
  },
]
