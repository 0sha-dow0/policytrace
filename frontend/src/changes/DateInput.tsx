import { useRef } from 'react'
import { TextInput } from '../components/TextInput'

type Props = {
  label: string
  name: string
  hint?: string
  error?: string
  value: string
  min: string
  max: string
  autoFocus?: boolean
  onChange: (date: string) => void
}

/**
 * A calendar date, as text like "2026-06-08" and never as a moment in time. Someone who picks a day in the
 * calendar with the mouse goes on to the reason right away, which saves a click. Someone who types stays here.
 */
export function DateInput({ label, name, hint, error, value, min, max, autoFocus, onChange }: Props) {
  const typing = useRef(false)
  return (
    <TextInput
      label={label}
      name={name}
      hint={hint}
      error={error}
      inputProps={{
        type: 'date',
        value,
        min,
        max,
        autoFocus,
        onKeyDown: () => {
          typing.current = true
        },
        onPointerDown: () => {
          typing.current = false
        },
        onChange: (event) => {
          onChange(event.target.value)
          if (!typing.current && event.target.value) {
            event.target.form?.querySelector<HTMLElement>('[name=reason]')?.focus()
          }
        },
      }}
    />
  )
}
