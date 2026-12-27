import { useState } from 'react'
import { useLiveAnswer } from '../api/useLiveAnswer'
import { ChoiceGroup } from '../components/ChoiceGroup'
import { fieldErrors } from '../components/fieldErrors'
import { TextInput } from '../components/TextInput'
import { businessTypes } from '../customers/customers'
import { formatMoney, parseMoneyInput } from '../format/money'
import type { PriceInputs } from '../policies/policies'
import { limits } from '../policies/quotes'
import { ChangeDialog, type DialogControls } from './ChangeDialog'
import { CorrectionPanel } from './CorrectionPanel'
import type { CorrectionPreview } from './previews'

export function CorrectPriceDialog(controls: DialogControls) {
  const { policy } = controls
  const before = policy.pricedWith
  const [sales, setSales] = useState(() => formatMoney(before.annualSales).slice(1))
  const [businessType, setBusinessType] = useState(before.businessType)
  const [limit, setLimit] = useState(before.limit)

  const annualSales = parseMoneyInput(sales)
  const after: PriceInputs | null = annualSales === null ? null : { annualSales, businessType, limit }
  const changed =
    annualSales !== before.annualSales || businessType !== before.businessType || limit !== before.limit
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
              onChange: (event) => setSales(event.target.value),
            }}
          />
          <ChoiceGroup
            label="Business type"
            name="businessType"
            error={previewErrors.businessType ?? errors.businessType}
            options={businessTypes}
            value={businessType}
            onChange={setBusinessType}
          />
          <ChoiceGroup
            label="Coverage limit"
            name="limit"
            error={previewErrors.limit ?? errors.limit}
            options={limits}
            value={limit}
            onChange={setLimit}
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
