import { useState } from 'react'
import { useLiveAnswer, type LiveAnswer } from '../api/useLiveAnswer'
import { AmountTable } from '../components/AmountTable'
import { ChoiceGroup } from '../components/ChoiceGroup'
import { fieldErrors } from '../components/fieldErrors'
import { Formula } from '../components/Formula'
import { LivePanel, PanelTotal } from '../components/LivePanel'
import { today } from '../format/dates'
import { formatMoney, isZero } from '../format/money'
import type { CancelledBy } from '../policies/policies'
import { ChangeDialog, type DialogControls } from './ChangeDialog'
import { DateInput } from './DateInput'
import type { CancellationPreview } from './previews'

export function CancelPolicyDialog(controls: DialogControls) {
  const { policy } = controls
  const [cancelledOn, setCancelledOn] = useState(() => (today() < policy.startDate ? policy.startDate : today()))
  const [cancelledBy, setCancelledBy] = useState<CancelledBy | null>(null)
  const preview = useLiveAnswer<CancellationPreview>(
    `/policies/${policy.id}/cancellation/preview`,
    cancelledOn && cancelledBy ? { cancelledOn, cancelledBy } : null,
  )
  const previewErrors = preview.state === 'failed' ? fieldErrors(preview.error) : {}

  return (
    <ChangeDialog
      {...controls}
      title={`Cancel policy ${policy.number}`}
      path={`/policies/${policy.id}/cancellation`}
      body={{ version: policy.version, cancelledOn, cancelledBy }}
      ready={preview.state === 'ready'}
      confirm="Cancel policy"
      dismiss="Keep policy"
      inputs={(errors) => (
        <>
          <ChoiceGroup
            label="Who asked to cancel"
            name="cancelledBy"
            hint="If the customer asked, a fee is kept: 10% of the credit for coverage that has already started."
            error={previewErrors.cancelledBy ?? errors.cancelledBy}
            options={[
              { value: 'CUSTOMER', label: 'The customer' },
              { value: 'INSURER', label: 'The insurer' },
            ]}
            value={cancelledBy}
            onChange={setCancelledBy}
          />
          <DateInput
            label="Cancelled from"
            name="cancelledOn"
            hint="The first day without coverage."
            error={previewErrors.cancelledOn ?? errors.cancelledOn}
            value={cancelledOn}
            min={policy.startDate}
            max={policy.endDate}
            onChange={setCancelledOn}
          />
        </>
      )}
      preview={<CancellationPanel preview={preview} />}
      reasonHint="One sentence. The customer sees it."
    >
      The days that are not used are credited. This cannot be undone.
      {policy.coverages.some((coverage) => coverage.status === 'AWAITING_SIGNATURE') &&
        ' Added coverage that is not signed yet is withdrawn.'}
    </ChangeDialog>
  )
}

const RESULT: Record<CancellationPreview['result'], string> = {
  REFUND: 'Goes back to the customer',
  DUE: 'The customer still owes',
  NOTHING: 'Nothing to pay or refund',
}

function CancellationPanel({ preview }: { preview: LiveAnswer<CancellationPreview> }) {
  return (
    <LivePanel
      id="what-changes"
      title="What changes"
      live={preview}
      missing="Choose who asked and a date to see what goes back."
      announce={({ result, amount }) => `${RESULT[result]}: ${formatMoney(amount)}`}
    >
      {({ credits, fee, unpaid, result, amount }) => (
        <>
          <AmountTable
            labelledBy="what-changes"
            headings={['Line', 'Amount']}
            lines={[
              ...credits.map((credit) => ({
                key: credit.coverageName,
                label: `Unused days: ${credit.coverageName}`,
                details: <Formula>{credit.formula}</Formula>,
                amount: credit.amount,
              })),
              ...(fee && !isZero(fee.amount)
                ? [
                    {
                      key: 'fee',
                      label: 'Early cancellation fee',
                      details: <Formula>{fee.formula}</Formula>,
                      amount: fee.amount,
                    },
                  ]
                : []),
              ...(isZero(unpaid)
                ? []
                : [{ key: 'unpaid', label: unpaid.startsWith('-') ? 'Open credit' : 'Not paid yet', amount: unpaid }]),
            ]}
          />
          <PanelTotal label={RESULT[result]} amount={amount} />
        </>
      )}
    </LivePanel>
  )
}
