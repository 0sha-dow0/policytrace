import { useState } from 'react'
import { TextInput } from '../components/TextInput'
import { customersQuery } from '../customers/customers'
import { refreshPolicies } from '../policies/policies'
import { ChangeDialog, type DialogControls } from './ChangeDialog'

export function CorrectCustomerDialog(controls: DialogControls) {
  const { customer } = controls.policy
  const [businessName, setBusinessName] = useState(customer.businessName)
  const [contactEmail, setContactEmail] = useState(customer.contactEmail)
  const changed = businessName.trim() !== customer.businessName || contactEmail.trim() !== customer.contactEmail

  return (
    <ChangeDialog
      {...controls}
      title="Correct the customer"
      path={`/customers/${customer.id}/corrections`}
      body={{ businessName, contactEmail: contactEmail.trim() }}
      ready={changed}
      confirm="Correct customer"
      onChanged={async (client) => {
        void client.invalidateQueries(customersQuery)
        await refreshPolicies(client)
      }}
      inputs={(errors) => (
        <>
          <TextInput
            label="Business name"
            name="businessName"
            error={errors.businessName}
            inputProps={{
              autoFocus: true,
              autoComplete: 'off',
              value: businessName,
              onChange: (event) => setBusinessName(event.target.value),
            }}
          />
          <TextInput
            label="Contact email"
            name="contactEmail"
            hint="Also the login of the customer, so the login changes with it."
            error={errors.contactEmail}
            inputProps={{
              type: 'email',
              autoComplete: 'off',
              autoCapitalize: 'none',
              spellCheck: false,
              value: contactEmail,
              onChange: (event) => setContactEmail(event.target.value),
            }}
          />
        </>
      )}
      reasonHint="One sentence. It is kept with every policy of this customer."
    >
      This changes no amounts. It applies to all policies of this customer. Signed documents keep the old name.
    </ChangeDialog>
  )
}
