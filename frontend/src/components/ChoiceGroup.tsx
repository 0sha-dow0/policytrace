import FormControl from '@mui/material/FormControl'
import FormControlLabel from '@mui/material/FormControlLabel'
import FormHelperText from '@mui/material/FormHelperText'
import FormLabel from '@mui/material/FormLabel'
import Radio from '@mui/material/Radio'
import RadioGroup from '@mui/material/RadioGroup'

type Props<T extends string> = {
  label: string
  name: string
  hint?: string
  error?: string
  options: { value: T; label: string }[]
  value: T | null
  onChange: (value: T) => void
}

/** One choice out of a few, all of them visible. */
export function ChoiceGroup<T extends string>({ label, name, hint, error, options, value, onChange }: Props<T>) {
  const labelId = `${name}-label`
  const hintId = `${name}-hint`
  const errorId = `${name}-error`
  return (
    <FormControl error={Boolean(error)}>
      <FormLabel id={labelId} sx={{ mb: hint ? 0 : undefined }}>
        {label}
      </FormLabel>
      {hint && (
        <FormHelperText id={hintId} error={false} sx={{ mt: 0 }}>
          {hint}
        </FormHelperText>
      )}
      <RadioGroup
        row
        name={name}
        aria-labelledby={labelId}
        aria-describedby={[error && errorId, hint && hintId].filter(Boolean).join(' ') || undefined}
        value={value ?? ''}
        onChange={(_event, chosen) => onChange(chosen as T)}
        sx={{ columnGap: 2 }}
      >
        {options.map((option) => (
          <FormControlLabel key={option.value} value={option.value} label={option.label} control={<Radio />} />
        ))}
      </RadioGroup>
      {error && <FormHelperText id={errorId}>{error}</FormHelperText>}
    </FormControl>
  )
}
