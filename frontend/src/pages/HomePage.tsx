import Box from '@mui/material/Box'
import Chip from '@mui/material/Chip'
import Typography from '@mui/material/Typography'
import type { Role } from '../api/auth'
import { PageHeading } from '../components/PageHeading'
import { useUser } from '../session/UserContext'
import { colors } from '../theme'

const ROLES: Record<Role, { name: string; color: string; policiesNote: string }> = {
  BROKER: {
    name: 'Broker',
    color: colors.cerulean,
    policiesNote: 'Creating customers and issuing policies arrives in a later milestone.',
  },
  POLICYHOLDER: {
    name: 'Policyholder',
    color: colors.pink,
    policiesNote: 'Your coverage, payments and statement arrive in a later milestone.',
  },
}

export function HomePage() {
  const user = useUser()
  const role = ROLES[user.role]

  return (
    <>
      <PageHeading title="Home">{user.customerName ?? 'Broker workspace'}</PageHeading>
      <Box sx={{ display: 'flex', flexWrap: 'wrap', alignItems: 'center', gap: 1.5, mt: 1.5 }}>
        <Chip label={role.name} sx={{ bgcolor: role.color, color: colors.ink, fontWeight: 600 }} />
        <Typography color="textSecondary" sx={{ overflowWrap: 'anywhere' }}>
          Signed in as {user.email}
        </Typography>
      </Box>
      <Box component="section" aria-labelledby="policies" sx={{ mt: 5, pt: 3, borderTop: 1, borderColor: 'divider' }}>
        <Typography variant="h2" id="policies">
          Policies
        </Typography>
        <Typography color="textSecondary" sx={{ mt: 1, maxWidth: '60ch' }}>
          Policies are not available yet. {role.policiesNote}
        </Typography>
      </Box>
    </>
  )
}
