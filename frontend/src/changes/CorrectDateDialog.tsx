import { useState } from 'react'
import { useLiveAnswer } from '../api/useLiveAnswer'
import { fieldErrors } from '../components/fieldErrors'
import { formatDate, shiftDate } from '../format/dates'
import type { Coverage } from '../policies/policies'
import { ChangeDialog, type DialogControls } from './ChangeDialog'
import { CorrectionPanel } from './CorrectionPanel'
import { DateInput } from './DateInput'
import type { CorrectionPreview } from './previews'

export function CorrectDateDialog({ coverage, ...controls }: DialogControls & { coverage: Coverage }) {
  const { policy } = controls
  const [effectiveDate, setEffectiveDate] = useState(coverage.effectiveDate)
  const changed = effectiveDate !== '' && effectiveDate !== coverage.effectiveDate
  const preview = useLiveAnswer<CorrectionPreview>(
    `/coverages/${coverage.id}/corrections/preview`,
    changed ? { effectiveDate } : null,
  )
  const previewErrors = preview.state === 'failed' ? fieldErrors(preview.error) : {}

  return (
    <ChangeDialog
      {...controls}
      title={`Correct the start date of ${coverage.name}`}
      path={`/coverages/${coverage.id}/corrections`}
      body={{ version: policy.version, effectiveDate }}
      ready={preview.state === 'ready'}
      confirm="Correct date"
      inputs={(errors) => (
        <DateInput
          label="Right start date"
          name="effectiveDate"
          hint={`Now it is ${formatDate(coverage.effectiveDate)}.`}
          error={previewErrors.effectiveDate ?? errors.effectiveDate}
          value={effectiveDate}
          min={policy.startDate}
          max={shiftDate(policy.cancellation?.cancelledOn ?? policy.endDate, { days: -1 })}
          autoFocus
          onChange={setEffectiveDate}
        />
      )}
      preview={<CorrectionPanel preview={preview} missing="Enter the right date to see what changes." />}
      reasonHint="One sentence. It is kept with the correction."
    >
      The old charge stays on the statement. It is taken back, and the right amount is charged.
    </ChangeDialog>
  )
}
