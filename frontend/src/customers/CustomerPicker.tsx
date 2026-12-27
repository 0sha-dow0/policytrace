import { useState } from 'react'
import Alert from '@mui/material/Alert'
import Autocomplete from '@mui/material/Autocomplete'
import Box from '@mui/material/Box'
import Button from '@mui/material/Button'
import FormControl from '@mui/material/FormControl'
import FormHelperText from '@mui/material/FormHelperText'
import FormLabel from '@mui/material/FormLabel'
import OutlinedInput from '@mui/material/OutlinedInput'
import Typography from '@mui/material/Typography'
import { useQuery } from '@tanstack/react-query'
import { QueryContent } from '../components/QueryContent'
import { formatMoney } from '../format/money'
import { businessTypeName, customersQuery, type Customer } from './customers'
import { NewCustomerForm } from './NewCustomerForm'

type Props = {
  customer: Customer | null
  onChange: (customer: Customer | null) => void
  error?: string
  disabled: boolean
}

/** Choose a customer, or create one without leaving the page. */
export function CustomerPicker({ customer, onChange, error, disabled }: Props) {
  const customers = useQuery(customersQuery)
  const [creating, setCreating] = useState(false)
  const [justCreated, setJustCreated] = useState<Customer | null>(null)
  const [leftForm, setLeftForm] = useState(false)

  return (
    <QueryContent query={customers}>
      {(list) =>
        creating || list.length === 0 ? (
          <NewCustomerForm
            autoFocus={creating}
            onCancel={
              list.length > 0
                ? () => {
                    setCreating(false)
                    setLeftForm(true)
                  }
                : undefined
            }
            onCreated={(created) => {
              onChange(created)
              setJustCreated(created)
              setCreating(false)
              setLeftForm(true)
            }}
          />
        ) : (
          <Box sx={{ display: 'grid', gap: 2, justifyItems: 'start' }}>
            {justCreated && justCreated.id === customer?.id && (
              <Alert severity="success" sx={{ overflowWrap: 'anywhere' }}>
                {justCreated.businessName} is created. They log in with {justCreated.contactEmail} and the shared
                demo password.
              </Alert>
            )}
            <CustomerSelect
              customers={list}
              customer={customer}
              onChange={onChange}
              error={error}
              disabled={disabled}
              // Continue here after creating a customer or going back to the list.
              autoFocus={leftForm}
            />
            <Button
              variant="outlined"
              disabled={disabled}
              onClick={() => {
                onChange(null)
                setCreating(true)
              }}
            >
              Create a new customer
            </Button>
          </Box>
        )
      }
    </QueryContent>
  )
}

type SelectProps = Props & { customers: Customer[]; autoFocus: boolean }

function CustomerSelect({ customers, customer, onChange, error, disabled, autoFocus }: SelectProps) {
  return (
    <Autocomplete
      fullWidth
      options={customers}
      value={customer}
      onChange={(_event, chosen) => onChange(chosen)}
      disabled={disabled}
      id="customerId"
      getOptionLabel={(option) => option.businessName}
      getOptionKey={(option) => option.id}
      isOptionEqualToValue={(option, value) => option.id === value.id}
      noOptionsText="No customer with this name"
      renderOption={({ key, ...props }, option) => (
        <Box component="li" key={key} {...props}>
          <Box>
            {option.businessName}
            <Typography variant="body2" color="textSecondary">
              {option.contactEmail}
            </Typography>
          </Box>
        </Box>
      )}
      renderInput={(params) => (
        <FormControl fullWidth error={Boolean(error)}>
          <FormLabel {...params.slotProps.inputLabel} htmlFor={params.id}>
            Customer
          </FormLabel>
          <OutlinedInput
            {...params.slotProps.input}
            id={params.id}
            disabled={params.disabled}
            autoFocus={autoFocus}
            placeholder="Search by name"
            sx={{ paddingBlock: '0 !important' }}
            slotProps={{
              input: { ...params.slotProps.htmlInput, 'aria-required': true, 'aria-describedby': 'customer-notes' },
            }}
          />
          <FormHelperText id="customer-notes" component="div">
            {error && <div>{error}</div>}
            {customer && (
              <Box sx={{ color: 'text.secondary' }}>
                {businessTypeName(customer.businessType)} with yearly sales of {formatMoney(customer.annualSales)}
              </Box>
            )}
          </FormHelperText>
        </FormControl>
      )}
    />
  )
}
