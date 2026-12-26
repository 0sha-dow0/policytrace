import { createTheme } from '@mui/material/styles'

export const colors = {
  ink: '#12312E',
  inkSoft: '#48625E',
  teal: '#0F7A70',
  tealDark: '#0B5E56',
  // Accents. Text on them is always ink, never white.
  cerulean: '#29BDAD',
  pink: '#FFA6D9',
  // Quiet versions of the accents for larger areas. Pink always means "your turn".
  mist: '#E5F5F3',
  blush: '#FFEAF6',
  quiet: '#EFF3F2',
  line: '#D3DEDC',
  fieldLine: '#6B827E',
}

/** Every amount uses digits of one width, so columns of numbers line up. */
export const amountStyle = { fontVariantNumeric: 'tabular-nums' }

/** Only for screen readers. */
export const visuallyHidden = {
  position: 'absolute',
  width: '1px',
  height: '1px',
  overflow: 'hidden',
  clipPath: 'inset(50%)',
  whiteSpace: 'nowrap',
}

const systemFonts = [
  'system-ui',
  '-apple-system',
  '"Segoe UI"',
  'Roboto',
  '"Helvetica Neue"',
  '"Noto Sans"',
  'Arial',
  'sans-serif',
].join(', ')

export const theme = createTheme({
  palette: {
    primary: { main: colors.teal, dark: colors.tealDark, contrastText: '#FFFFFF' },
    text: { primary: colors.ink, secondary: colors.inkSoft },
    background: { default: '#FFFFFF', paper: '#FFFFFF' },
    divider: colors.line,
  },
  shape: { borderRadius: 6 },
  focusVisible: { outline: `3px solid ${colors.ink}`, outlineOffset: '2px' },
  motion: { reducedMotion: 'system' },
  typography: {
    fontFamily: systemFonts,
    h1: { fontSize: '2rem', lineHeight: 1.2, fontWeight: 700, letterSpacing: '-0.02em' },
    h2: { fontSize: '1.1875rem', lineHeight: 1.35, fontWeight: 650, letterSpacing: '-0.005em' },
    body1: { fontSize: '1rem', lineHeight: 1.55 },
    body2: { fontSize: '0.9375rem', lineHeight: 1.5 },
    button: { fontSize: '1rem', fontWeight: 600, textTransform: 'none' },
  },
  components: {
    MuiCssBaseline: {
      styleOverrides: { p: { textWrap: 'pretty' }, 'h1, h2': { textWrap: 'balance' } },
    },
    MuiButton: {
      defaultProps: { disableElevation: true },
      styleOverrides: {
        root: { minHeight: 44, paddingInline: 20, whiteSpace: 'nowrap', flexShrink: 0 },
        sizeLarge: { minHeight: 48 },
        // A busy button keeps its color, so it does not look broken or switched off.
        contained: {
          '&.MuiButton-loading': { backgroundColor: colors.tealDark },
          '& .MuiButton-loadingIndicator': { color: '#FFFFFF' },
        },
      },
    },
    MuiOutlinedInput: {
      styleOverrides: {
        input: { height: 24, paddingBlock: 12 },
        notchedOutline: { borderColor: colors.fieldLine },
      },
    },
    MuiFormLabel: {
      styleOverrides: {
        root: {
          marginBottom: 6,
          fontWeight: 600,
          color: colors.ink,
          '&.Mui-focused:not(.Mui-error)': { color: colors.ink },
        },
      },
    },
    MuiFormHelperText: {
      styleOverrides: { root: { marginInline: 0, fontSize: '0.9375rem' } },
    },
    MuiAlert: {
      styleOverrides: {
        root: {
          fontSize: '1rem',
          lineHeight: 1.5,
          '&:focus': { outline: 'none' },
          // On a phone the button goes below the text instead of squeezing it.
          '@media (max-width: 599px)': {
            flexWrap: 'wrap',
            '& .MuiAlert-message': { flex: '1 1 0', minWidth: '70%' },
            '& .MuiAlert-action': { margin: '0 0 0 14px', padding: 0 },
          },
        },
      },
    },
    MuiLink: {
      defaultProps: { underline: 'always' },
      styleOverrides: { root: { fontWeight: 600, textUnderlineOffset: '0.2em' } },
    },
    MuiTableCell: {
      styleOverrides: {
        root: {
          fontSize: '1rem',
          lineHeight: 1.5,
          padding: '14px 24px 14px 0',
          borderColor: colors.line,
          '&:last-child': { paddingRight: 0 },
        },
        head: { fontSize: '0.9375rem', fontWeight: 600, color: colors.inkSoft, paddingBlock: 8 },
      },
    },
    MuiDialog: {
      styleOverrides: {
        // Room for two buttons side by side on a phone.
        paper: {
          '@media (max-width: 599px)': {
            '&:not(.MuiDialog-paperFullScreen)': { margin: 16, width: 'calc(100% - 32px)' },
          },
        },
      },
    },
    MuiDialogTitle: {
      styleOverrides: { root: { fontSize: '1.375rem', lineHeight: 1.3, fontWeight: 700, letterSpacing: '-0.01em' } },
    },
  },
})
