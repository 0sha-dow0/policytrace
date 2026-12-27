import { useLayoutEffect, useRef, useState, type FormEvent } from 'react'
import Box from '@mui/material/Box'
import Button from '@mui/material/Button'
import { ActionAlert } from '../components/ActionAlert'
import { ChoiceGroup } from '../components/ChoiceGroup'
import { fieldErrors } from '../components/fieldErrors'
import { TextInput } from '../components/TextInput'
import { formatMoney, parseMoneyInput } from '../format/money'
import { businessTypes, useCreateCustomer, type BusinessType, type Customer } from './customers'

type Props = {
  onCreated: (customer: Customer) => void
  /** Missing when there is no customer to go back to. */
  onCancel?: () => void
  /** On when someone asked for the form. Not when it is simply part of a new page, whose heading has the focus. */
  autoFocus: boolean
}

// The same limit as on the server. Said in words, because an input that cuts a pasted address off hides the mistake.
const LONGEST_EMAIL = 100

export function NewCustomerForm({ onCreated, onCancel, autoFocus }: Props) {
  const form = useRef<HTMLFormElement>(null)
  const [businessType, setBusinessType] = useState<BusinessType | null>(null)
  /** Mistakes found here, so nothing was sent. */
  const [ownErrors, setOwnErrors] = useState<Record<string, string>>({})
  const create = useCreateCustomer(onCreated)
  const errors = { ...fieldErrors(create.error), ...ownErrors }
  const busy = create.isPending

  useLayoutEffect(() => {
    if (Object.keys(errors).length > 0) {
      form.current?.querySelector<HTMLElement>('[aria-invalid=true]')?.focus()
    }
  }, [create.error, ownErrors])

  const send = () => {
    if (!form.current) {
      return
    }
    const typed = new FormData(form.current)
    const sales = String(typed.get('annualSales'))
    const annualSales = parseMoneyInput(sales)
    const contactEmail = String(typed.get('contactEmail')).trim()

    const mistakes: Record<string, string> = {}
    if (sales.trim() !== '' && annualSales === null) {
      mistakes.annualSales = 'Enter an amount in dollars, for example 500,000.'
    }
    if (contactEmail.length > LONGEST_EMAIL) {
      mistakes.contactEmail = `Use at most ${LONGEST_EMAIL} characters.`
    }
    setOwnErrors(mistakes)
    if (Object.keys(mistakes).length > 0) {
      create.reset()
      return
    }
    create.start({
      businessName: String(typed.get('businessName')),
      businessType,
      annualSales: annualSales ?? '',
      contactEmail,
    })
  }

  return (
    <Box
      component="form"
      ref={form}
      noValidate
      aria-label="New customer"
      onSubmit={(event: FormEvent<HTMLFormElement>) => {
        event.preventDefault()
        send()
      }}
      sx={{ display: 'grid', gap: 3 }}
    >
      <TextInput
        label="Business name"
        name="businessName"
        error={errors.businessName}
        inputProps={{ autoFocus, autoComplete: 'off', readOnly: busy }}
      />
      <ChoiceGroup
        label="Business type"
        name="businessType"
        hint="Sets the rate for the main coverage."
        error={errors.businessType}
        options={businessTypes}
        value={businessType}
        onChange={setBusinessType}
      />
      <TextInput
        label="Yearly sales"
        name="annualSales"
        hint="The main price grows with the sales of the business."
        error={errors.annualSales}
        prefix="$"
        inputProps={{
          inputMode: 'decimal',
          autoComplete: 'off',
          placeholder: '500,000',
          readOnly: busy,
          onBlur: (event) => {
            // Shows 500000 as 500,000.00, so a missing or extra zero stands out.
            const amount = parseMoneyInput(event.target.value)
            if (amount) {
              event.target.value = formatMoney(amount).slice(1)
            }
          },
        }}
      />
      <TextInput
        label="Contact email"
        name="contactEmail"
        hint="Use a made-up address. The customer logs in with this email and the shared demo password."
        error={errors.contactEmail}
        inputProps={{ type: 'email', autoComplete: 'off', autoCapitalize: 'none', spellCheck: false, readOnly: busy }}
      />
      <ActionAlert
        error={create.error}
        onTryAgain={send}
        fields={['businessName', 'businessType', 'annualSales', 'contactEmail']}
      />
      <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 1.5 }}>
        <Button type="submit" variant="contained" loading={busy}>
          Create customer
        </Button>
        {onCancel && (
          <Button variant="outlined" onClick={onCancel} disabled={busy}>
            Choose an existing customer
          </Button>
        )}
      </Box>
    </Box>
  )
}
