import { useState } from 'react'
import Typography from '@mui/material/Typography'
import { useLiveAnswer } from '../api/useLiveAnswer'
import { AmountTable } from '../components/AmountTable'
import { ChoiceGroup } from '../components/ChoiceGroup'
import { fieldErrors } from '../components/fieldErrors'
import { Formula } from '../components/Formula'
import { LivePanel } from '../components/LivePanel'
import { shiftDate, today } from '../format/dates'
import { formatMoney } from '../format/money'
import { addOns, coverageHints, type AddOn } from '../policies/coverages'
import type { Policy } from '../policies/policies'
import { ChangeDialog, type DialogControls } from './ChangeDialog'
import { afterwards, AmountAfterwards } from './CorrectionPanel'
import { DateInput } from './DateInput'
import type { AddedCoveragePreview } from './previews'

/** What the policy does not have yet. */
export function missingAddOns(policy: Policy) {
  return addOns.filter(
    ({ code }) => !policy.coverages.some((coverage) => coverage.code === code && coverage.status !== 'WITHDRAWN'),
  )
}

export function AddCoverageDialog(controls: DialogControls) {
  const { policy } = controls
  const options = missingAddOns(policy).map(({ code, name }) => ({ value: code, label: name }))
  const lastDay = shiftDate(policy.endDate, { days: -1 })
  const [code, setCode] = useState<AddOn | null>(options.length === 1 ? options[0]!.value : null)
  const [effectiveDate, setEffectiveDate] = useState(() =>
    today() < policy.startDate ? policy.startDate : today() > lastDay ? lastDay : today(),
  )
  const preview = useLiveAnswer<AddedCoveragePreview>(
    `/policies/${policy.id}/coverages/preview`,
    code && effectiveDate ? { code, effectiveDate } : null,
  )
  const previewErrors = preview.state === 'failed' ? fieldErrors(preview.error) : {}

  return (
    <ChangeDialog
      {...controls}
      title="Add coverage"
      path={`/policies/${policy.id}/coverages`}
      body={{ version: policy.version, code, effectiveDate }}
      ready={preview.state === 'ready'}
      confirm="Add coverage"
      withReason={false}
      inputs={(errors) => (
        <>
          <ChoiceGroup
            label="Coverage"
            name="code"
            hint={code ? coverageHints[code] : undefined}
            error={previewErrors.code ?? errors.code}
            options={options}
            value={code}
            onChange={setCode}
          />
          <DateInput
            label="Start date"
            name="effectiveDate"
            hint="Any day of the policy, also in the past."
            error={previewErrors.effectiveDate ?? errors.effectiveDate}
            value={effectiveDate}
            min={policy.startDate}
            max={lastDay}
            onChange={setEffectiveDate}
          />
        </>
      )}
      preview={
        <LivePanel
          id="what-changes"
          title="What changes"
          live={preview}
          missing="Choose a coverage and a start date to see the charge."
          announce={(answer) => `Charge: ${formatMoney(answer.charge)}. ${afterwards(answer)}`}
        >
          {(answer) => (
            <>
              <AmountTable
                labelledBy="what-changes"
                headings={['Coverage', 'Amount']}
                lines={[
                  {
                    key: answer.code,
                    label: `New: ${answer.name}`,
                    details: <Formula>{answer.formula}</Formula>,
                    amount: answer.charge,
                  },
                ]}
              />
              <AmountAfterwards {...answer} />
              <Typography variant="body2" sx={{ mt: 1.5 }}>
                Nothing is charged until the customer signs.
              </Typography>
            </>
          )}
        </LivePanel>
      }
    >
      The customer signs a document for this coverage first. The policy stays active the whole time.
    </ChangeDialog>
  )
}
