import { useState, type FormEvent } from 'react'
import Box from '@mui/material/Box'
import Button from '@mui/material/Button'
import Checkbox from '@mui/material/Checkbox'
import FormControl from '@mui/material/FormControl'
import FormControlLabel from '@mui/material/FormControlLabel'
import FormHelperText from '@mui/material/FormHelperText'
import FormLabel from '@mui/material/FormLabel'
import MuiLink from '@mui/material/Link'
import Typography from '@mui/material/Typography'
import { useQueryClient } from '@tanstack/react-query'
import { Link, useNavigate } from 'react-router'
import { postOnceOnly } from '../api/actionKeys'
import { useAction } from '../api/useAction'
import { ActionAlert } from '../components/ActionAlert'
import { ChoiceGroup } from '../components/ChoiceGroup'
import { fieldErrors } from '../components/fieldErrors'
import { PageHeading } from '../components/PageHeading'
import { Section } from '../components/Section'
import { TextInput } from '../components/TextInput'
import { CustomerPicker } from '../customers/CustomerPicker'
import type { Customer } from '../customers/customers'
import { shiftDate, today } from '../format/dates'
import { addOns, coverageHints, type AddOn } from './coverages'
import { refreshAfterError, showChangedPolicy, type Policy } from './policies'
import { PricePanel } from './PricePanel'
import { useLivePrice, type Limit, type Terms } from './quotes'

const FORM_ID = 'terms'
const START_DATE_HINT =
  'Up to 90 days ahead or one year back. Real insurers rarely allow past dates. This demo does, so you can try more.'

export function NewPolicyPage() {
  const client = useQueryClient()
  const navigate = useNavigate()
  const [customer, setCustomer] = useState<Customer | null>(null)
  const [limit, setLimit] = useState<Limit>('ONE_MILLION')
  const [startDate, setStartDate] = useState(today)
  const [chosenAddOns, setChosenAddOns] = useState<AddOn[]>([])

  const terms: Terms | null =
    customer && startDate ? { customerId: customer.id, limit, startDate, addOns: chosenAddOns } : null
  const price = useLivePrice(terms)
  const issue = useAction({
    mutationFn: (agreed: Terms) => postOnceOnly<Policy>('/policies', agreed),
    onSuccess: async (policy) => {
      await showChangedPolicy(client, policy)
      await navigate(`/policies/${policy.id}`)
    },
    onError: (error) => refreshAfterError(client, error),
  })

  const busy = issue.isPending || issue.isSuccess
  // What the server said about the terms on screen. An answer about earlier terms no longer counts.
  const issueError = JSON.stringify(issue.variables) === JSON.stringify(terms) ? issue.error : null
  const errors = { ...fieldErrors(issueError), ...(price.state === 'failed' && fieldErrors(price.error)) }

  const send = () => {
    if (terms && price.state === 'ready' && !busy) {
      issue.start(terms)
    }
  }

  return (
    <>
      <MuiLink component={Link} to="/" sx={{ display: 'inline-block', py: 0.5, mb: 1.5 }}>
        All policies
      </MuiLink>
      <PageHeading title="New policy">New policy</PageHeading>
      <Typography color="textSecondary" sx={{ mt: 0.5, maxWidth: '65ch' }}>
        A general liability policy for one year. The customer signs it first and pays after that.
      </Typography>
      <Box
        sx={{
          mt: 4,
          display: 'grid',
          gridTemplateColumns: { md: 'minmax(0, 1fr) minmax(360px, 420px)' },
          columnGap: 8,
          rowGap: 5,
          alignItems: 'start',
        }}
      >
        <Box sx={{ display: 'grid', gap: 5, minWidth: 0 }}>
          <Section id="customer" title="Who is insured">
            <CustomerPicker customer={customer} onChange={setCustomer} error={errors.customerId} disabled={busy} />
          </Section>
          <Section id="terms-heading" title="What is covered">
            <Box
              component="form"
              id={FORM_ID}
              noValidate
              aria-labelledby="terms-heading"
              onSubmit={(event: FormEvent<HTMLFormElement>) => {
                event.preventDefault()
                send()
              }}
            >
              <Box
                component="fieldset"
                disabled={busy}
                sx={{ border: 0, m: 0, p: 0, minWidth: 0, display: 'grid', gap: 3.5 }}
              >
                <TextInput
                  label="Start date"
                  name="startDate"
                  hint={START_DATE_HINT}
                  error={errors.startDate}
                  inputProps={{
                    type: 'date',
                    value: startDate,
                    min: shiftDate(today(), { years: -1, days: 1 }),
                    max: shiftDate(today(), { days: 90 }),
                    onChange: (event) => setStartDate(event.target.value),
                  }}
                />
                <ChoiceGroup
                  label="Coverage limit"
                  name="limit"
                  hint="The most the policy pays for one claim."
                  error={errors.limit}
                  options={[
                    { value: 'ONE_MILLION', label: '$1,000,000' },
                    { value: 'TWO_MILLION', label: '$2,000,000' },
                  ]}
                  value={limit}
                  onChange={setLimit}
                />
                <AddOnChoices chosen={chosenAddOns} onChange={setChosenAddOns} error={errors.addOns} />
              </Box>
            </Box>
          </Section>
        </Box>
        <Box sx={{ position: { md: 'sticky' }, top: 24 }}>
          <PricePanel
            price={price}
            missing={customer ? 'Enter a start date to see the price.' : 'Choose a customer to see the price.'}
          >
            <ActionAlert
              error={issueError}
              onTryAgain={send}
              neverTwice
              fields={['customerId', 'limit', 'startDate', 'addOns']}
            />
            <Button
              type="submit"
              form={FORM_ID}
              variant="contained"
              size="large"
              disabled={price.state !== 'ready'}
              loading={busy}
            >
              Issue policy
            </Button>
            <Typography variant="body2">Nothing is charged until the customer signs.</Typography>
          </PricePanel>
        </Box>
      </Box>
    </>
  )
}

type AddOnProps = { chosen: AddOn[]; onChange: (chosen: AddOn[]) => void; error?: string }

function AddOnChoices({ chosen, onChange, error }: AddOnProps) {
  return (
    <FormControl component="fieldset" error={Boolean(error)}>
      <FormLabel component="legend" sx={{ mb: 0 }}>
        Added coverage
      </FormLabel>
      <FormHelperText error={false} sx={{ mt: 0, mb: 1 }}>
        Optional extras on top of general liability, each with a fixed yearly price.
      </FormHelperText>
      <Box sx={{ display: 'grid', gap: 1 }}>
        {addOns.map(({ code, name }) => (
          <FormControlLabel
            key={code}
            sx={{ alignItems: 'flex-start' }}
            control={
              <Checkbox
                checked={chosen.includes(code)}
                sx={{ mt: '-9px' }}
                onChange={(_event, checked) => {
                  const others = chosen.filter((one) => one !== code)
                  // Always in the same order, so the same choice is always the same question to the server.
                  onChange(checked ? [...others, code].sort() : others)
                }}
              />
            }
            label={
              <>
                {name}
                <Typography variant="body2" color="textSecondary">
                  {coverageHints[code]}
                </Typography>
              </>
            }
          />
        ))}
      </Box>
      {error && <FormHelperText>{error}</FormHelperText>}
    </FormControl>
  )
}
