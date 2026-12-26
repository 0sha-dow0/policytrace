import { createTheme } from '@mui/material/styles'

export const colors = {
  ink: '#12312E',
  inkSoft: '#48625E',
  teal: '#0F7A70',
  tealDark: '#0B5E56',
  // Accents. Text on them is always ink, never white.
  cerulean: '#29BDAD',
  pink: '#FFA6D9',
  line: '#D3DEDC',
  fieldLine: '#6B827E',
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
    MuiButton: {
      defaultProps: { disableElevation: true },
      styleOverrides: {
        root: { minHeight: 44, paddingInline: 20 },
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
      styleOverrides: { root: { fontSize: '1rem', lineHeight: 1.5 } },
    },
  },
})
