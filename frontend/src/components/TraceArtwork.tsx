import { colors } from '../theme'

/**
 * The idea of the product as a drawing: the lines of a statement on one trace. The struck line stays,
 * and the pink one that replaces it branches off. No numbers, so nobody mistakes it for real data.
 */
export function TraceArtwork() {
  const { ink, pink } = colors
  return (
    <svg viewBox="0 0 440 520" width="100%" aria-hidden="true" style={{ display: 'block', maxWidth: 440 }}>
      <g fill="none" stroke={ink} strokeWidth="5" strokeLinecap="round">
        <path d="M40 40V480" />
        <path d="M40 216v52a32 32 0 0 0 32 32h22" />
      </g>
      <g stroke={ink} strokeWidth="14" strokeLinecap="round">
        <path d="M94 40H300M370 40h50" />
        <path d="M94 128H250M370 128h50" />
        <path d="M94 216H330M370 216h50" opacity="0.35" />
        <path d="M150 300H330M370 300h50" />
        <path d="M94 392H214M370 392h50" />
        <path d="M94 480H280M370 480h50" />
      </g>
      <path d="M80 216H434" stroke={ink} strokeWidth="4" strokeLinecap="round" />
      <g stroke={ink} strokeWidth="5" fill="#FFFFFF">
        <circle cx="40" cy="40" r="13" />
        <circle cx="40" cy="128" r="13" />
        <circle cx="40" cy="216" r="13" />
        <circle cx="40" cy="392" r="13" />
        <circle cx="40" cy="480" r="13" />
        <circle cx="110" cy="300" r="17" fill={pink} />
      </g>
    </svg>
  )
}
