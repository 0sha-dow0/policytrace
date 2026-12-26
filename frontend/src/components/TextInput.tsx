import type { InputHTMLAttributes, Ref } from 'react'
import FormControl from '@mui/material/FormControl'
import FormHelperText from '@mui/material/FormHelperText'
import FormLabel from '@mui/material/FormLabel'
import OutlinedInput from '@mui/material/OutlinedInput'

type Props = {
  label: string
  name: string
  error?: string
  inputRef: Ref<HTMLInputElement>
  inputProps: InputHTMLAttributes<HTMLInputElement>
}

/** A required input with its label always visible above it and its error text tied to it. */
export function TextInput({ label, name, error, inputRef, inputProps }: Props) {
  const errorId = `${name}-error`
  return (
    <FormControl fullWidth error={Boolean(error)}>
      <FormLabel htmlFor={name}>
        {label}
      </FormLabel>
      <OutlinedInput
        id={name}
        name={name}
        inputRef={inputRef}
        slotProps={{
          input: { ...inputProps, 'aria-required': true, 'aria-describedby': error ? errorId : undefined },
        }}
      />
      {error && <FormHelperText id={errorId}>{error}</FormHelperText>}
    </FormControl>
  )
}
