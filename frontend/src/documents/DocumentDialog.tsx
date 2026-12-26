import { useId } from 'react'
import Box from '@mui/material/Box'
import Button from '@mui/material/Button'
import Dialog from '@mui/material/Dialog'
import DialogActions from '@mui/material/DialogActions'
import DialogTitle from '@mui/material/DialogTitle'
import { useTheme } from '@mui/material/styles'
import Typography from '@mui/material/Typography'
import useMediaQuery from '@mui/material/useMediaQuery'
import { useQuery } from '@tanstack/react-query'
import { QueryContent } from '../components/QueryContent'
import { WithNumber } from '../components/WithNumber'
import { documentsQuery } from '../policies/policies'
import { colors } from '../theme'

type Props = { policyId: number; documentId: number; open: boolean; onClose: () => void }

/** Shows a document exactly as it was sent for signing. Fills the whole screen on a phone. */
export function DocumentDialog({ policyId, documentId, open, onClose }: Props) {
  const titleId = useId()
  const onPhone = useMediaQuery(useTheme().breakpoints.down('sm'))
  const documents = useQuery({ ...documentsQuery(policyId), enabled: open })

  return (
    <Dialog
      open={open}
      onClose={onClose}
      fullScreen={onPhone}
      fullWidth
      maxWidth="md"
      aria-labelledby={titleId}
      slotProps={{ paper: { sx: { height: '100%' } } }}
    >
      <DialogTitle id={titleId}>
        <WithNumber>{documents.data?.find((document) => document.id === documentId)?.title ?? 'Document'}</WithNumber>
      </DialogTitle>
      <Box sx={{ flexGrow: 1, minHeight: 0, display: 'flex', flexDirection: 'column', px: { xs: 0, sm: 3 } }}>
        <QueryContent query={documents}>
          {(all) => {
            const document = all.find((one) => one.id === documentId)
            // An empty sandbox: no scripts, no forms, no links that leave, and no access to this page.
            return document ? (
              <Box
                component="iframe"
                title={document.title}
                sandbox=""
                srcDoc={document.content}
                sx={{ flexGrow: 1, width: '100%', border: 0, borderBlock: `1px solid ${colors.line}` }}
              />
            ) : (
              <Typography role="alert" sx={{ px: 3 }}>
                This document is not available any more. Please reload the page.
              </Typography>
            )
          }}
        </QueryContent>
      </Box>
      <DialogActions sx={{ px: 3, py: 2 }}>
        <Button variant="contained" onClick={onClose}>
          Close
        </Button>
      </DialogActions>
    </Dialog>
  )
}
