import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { useLiveAnswer } from '../api/useLiveAnswer'
import { ChoiceGroup } from '../components/ChoiceGroup'
import { fieldErrors } from '../components/fieldErrors'
import { TextInput } from '../components/TextInput'
import { businessTypes, customersQuery, type BusinessType } from '../customers/customers'
import { formatMoney, parseMoneyInput } from '../format/money'
import type { Policy } from '../policies/policies'
import { limits, type Limit } from '../policies/quotes'
import { ChangeDialog, type DialogControls } from './ChangeDialog'
import { CorrectionPanel } from './CorrectionPanel'
import type { CorrectionPreview, PriceInputs } from './previews'

export function CorrectPriceDialog(controls: DialogControls) {
  const { policy } = controls
  const before = usePriceInputs(policy)
  const [typedSales, setTypedSales] = useState<string | null>(null)
  const [newType, setNewType] = useState<BusinessType | null>(null)
  const [newLimit, setNewLimit] = useState<Limit | null>(null)

  const sales = typedSales ?? (before ? formatMoney(before.annualSales).slice(1) : '')
  const annualSales = parseMoneyInput(sales)
  const after: PriceInputs | null =
    before && annualSales !== null
      ? { annualSales, businessType: newType ?? before.businessType, limit: newLimit ?? before.limit }
      : null
  const changed = after !== null && JSON.stringify(after) !== JSON.stringify(before)
  const preview = useLiveAnswer<CorrectionPreview>(
    `/policies/${policy.id}/price-corrections/preview`,
    changed ? after : null,
  )
  const previewErrors = preview.state === 'failed' ? fieldErrors(preview.error) : {}
  const notAnAmount = annualSales === null && sales.trim() !== ''

  return (
    <ChangeDialog
      {...controls}
      title="Correct sales, type or limit"
      path={`/policies/${policy.id}/price-corrections`}
      body={{ version: policy.version, ...after }}
      ready={preview.state === 'ready'}
      confirm="Correct price"
      inputs={(errors) => (
        <>
          <TextInput
            label="Yearly sales"
            name="annualSales"
            prefix="$"
            error={
              notAnAmount
                ? 'Enter an amount in dollars, for example 500,000.'
                : (previewErrors.annualSales ?? errors.annualSales)
            }
            inputProps={{
              inputMode: 'decimal',
              autoComplete: 'off',
              autoFocus: true,
              value: sales,
              onChange: (event) => setTypedSales(event.target.value),
            }}
          />
          <ChoiceGroup
            label="Business type"
            name="businessType"
            error={previewErrors.businessType ?? errors.businessType}
            options={businessTypes}
            value={newType ?? before?.businessType ?? null}
            onChange={setNewType}
          />
          <ChoiceGroup
            label="Coverage limit"
            name="limit"
            error={previewErrors.limit ?? errors.limit}
            options={limits}
            value={newLimit ?? before?.limit ?? null}
            onChange={setNewLimit}
          />
        </>
      )}
      preview={<CorrectionPanel preview={preview} missing="Change at least one of them to see the new price." />}
      reasonHint="One sentence. It is kept with the correction."
    >
      The price of the main coverage is calculated again for the whole policy period.
    </ChangeDialog>
  )
}

/**
 * What the price of this policy depends on today. The policy page has no field for the sales and the business
 * type. The sales are the first amount in its price formula, which is right even when the customer's record has
 * changed since. The type is only in the customer's record.
 */
function usePriceInputs(policy: Policy): PriceInputs | null {
  const customers = useQuery(customersQuery)
  const customer = customers.data?.find((one) => one.id === policy.customer.id)
  if (!customer) {
    return null
  }
  const [firstAmount] = policy.basePriceFormula.split(' ')
  return {
    annualSales: parseMoneyInput(firstAmount ?? '') ?? customer.annualSales,
    businessType: customer.businessType,
    limit: policy.limitAmount === '2000000.00' ? 'TWO_MILLION' : 'ONE_MILLION',
  }
}
