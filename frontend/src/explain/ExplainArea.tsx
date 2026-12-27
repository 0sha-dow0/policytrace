import { useId, useRef, useState, type ReactNode } from 'react'
import Box from '@mui/material/Box'
import Button from '@mui/material/Button'
import Drawer from '@mui/material/Drawer'
import type { Policy } from '../policies/policies'
import { ExplainContext, type Explain } from './ExplainContext'
import type { Topic } from './explanations'
import { TopicContent } from './TopicContent'

/** Everything about one policy whose amounts can be opened. They all share this one side panel. */
export function ExplainArea({ policy, children }: { policy: Policy; children: ReactNode }) {
  const [open, setOpen] = useState(false)
  // The way from the amount that was pressed to the one on screen, for the way back.
  const [trail, setTrail] = useState<Topic[]>([])
  const openedBy = useRef<HTMLElement | null>(null)
  const titleId = useId()
  const topic = trail.at(-1)

  const explain: Explain = (next, pressed) => {
    if (open) {
      setTrail([...trail, next])
    } else {
      openedBy.current = pressed
      setTrail([next])
      setOpen(true)
    }
  }

  return (
    <ExplainContext value={explain}>
      {children}
      <Drawer
        anchor="right"
        open={open}
        onClose={() => setOpen(false)}
        // Done below, because Safari does not give a button the focus when it is clicked.
        disableRestoreFocus
        slotProps={{
          paper: { 'aria-labelledby': titleId, sx: { width: { xs: '100%', sm: 480 } } },
          transition: { onExited: () => openedBy.current?.focus() },
        }}
      >
        {/* Stays in reach while a long list scrolls. */}
        <Box
          sx={{
            position: 'sticky',
            top: 0,
            zIndex: 1,
            bgcolor: 'background.paper',
            display: 'flex',
            justifyContent: 'space-between',
            px: { xs: 0, sm: 1.5 },
            py: 1,
          }}
        >
          {trail.length > 1 ? <Button onClick={() => setTrail(trail.slice(0, -1))}>Back</Button> : <span />}
          <Button onClick={() => setOpen(false)}>Close</Button>
        </Box>
        <Box sx={{ px: { xs: 2.5, sm: 4 }, pb: 5 }}>
          {topic && <TopicContent key={trail.length} topic={topic} policy={policy} titleId={titleId} />}
        </Box>
      </Drawer>
    </ExplainContext>
  )
}
