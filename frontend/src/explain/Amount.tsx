import Box from '@mui/material/Box'
import { formatMoney } from '../format/money'
import { amountStyle, colors } from '../theme'
import { useExplain } from './ExplainContext'
import type { Topic } from './explanations'

/** An amount that opens its explanation. It looks like an amount, and the dotted line says there is more. */
export function Amount(topic: Topic) {
  const explain = useExplain()
  const shown = formatMoney(topic.amount)
  return (
    <Box
      component="button"
      type="button"
      aria-label={`Explain ${shown}, ${topic.title.charAt(0).toLowerCase()}${topic.title.slice(1)}`}
      aria-haspopup="dialog"
      onClick={(event) => explain(topic, event.currentTarget)}
      sx={{
        ...amountStyle,
        font: 'inherit',
        letterSpacing: 'inherit',
        color: 'inherit',
        bgcolor: 'transparent',
        border: 0,
        p: 0,
        borderRadius: 0.5,
        whiteSpace: 'nowrap',
        cursor: 'pointer',
        textDecoration: `underline dotted ${colors.fieldLine}`,
        textDecorationThickness: 'max(1.5px, 0.06em)',
        textUnderlineOffset: '0.22em',
        '&:hover': { color: colors.tealDark, textDecorationStyle: 'solid', textDecorationColor: 'currentColor' },
        '&:focus-visible': { outline: `3px solid ${colors.ink}`, outlineOffset: '2px' },
      }}
    >
      {shown}
    </Box>
  )
}
