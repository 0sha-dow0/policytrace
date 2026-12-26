import type { InputHTMLAttributes, Ref } from 'react'
import FormControl from '@mui/material/FormControl'
import FormHelperText from '@mui/material/FormHelperText'
import FormLabel from '@mui/material/FormLabel'
import OutlinedInput from '@mui/material/OutlinedInput'

type Props = {
  label: string
  name: string
  hint?: string
  error?: string
  /** Shown inside the input, before the text. */
  prefix?: string
  /** Several lines, for longer text such as a reason. */
  multiline?: boolean
  inputRef?: Ref<HTMLInputElement>
  inputProps?: InputHTMLAttributes<HTMLInputElement>
}

/** A required input with its label always visible above it, and its hint and error text tied to it. */
export function TextInput({ label, name, hint, error, prefix, multiline, inputRef, inputProps }: Props) {
  const hintId = `${name}-hint`
  const errorId = `${name}-error`
  const describedBy = [error && errorId, hint && hintId].filter(Boolean).join(' ')
  return (
    <FormControl fullWidth error={Boolean(error)}>
      <FormLabel htmlFor={name}>{label}</FormLabel>
      <OutlinedInput
        id={name}
        name={name}
        inputRef={inputRef}
        multiline={multiline}
        minRows={multiline ? 3 : undefined}
        startAdornment={prefix && <span aria-hidden="true" style={{ marginRight: 4 }}>{prefix}</span>}
        sx={multiline ? { paddingBlock: 0 } : undefined}
        slotProps={{
          input: { ...inputProps, 'aria-required': true, 'aria-describedby': describedBy || undefined },
        }}
      />
      {error && <FormHelperText id={errorId}>{error}</FormHelperText>}
      {hint && (
        <FormHelperText id={hintId} error={false}>
          {hint}
        </FormHelperText>
      )}
    </FormControl>
  )
}
