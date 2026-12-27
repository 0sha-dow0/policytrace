import type { RefObject } from 'react'
import Box from '@mui/material/Box'
import { Section } from '../components/Section'
import { formatMoney, isZero } from '../format/money'
import { openRefund } from '../refunds/refunds'
import type { Coverage, Policy } from '../policies/policies'
import { visuallyHidden } from '../theme'
import { AddCoverageDialog, missingAddOns } from './AddCoverageDialog'
import { CancelPolicyDialog } from './CancelPolicyDialog'
import { ChangeButton, ChangeDialog } from './ChangeDialog'
import { CorrectCustomerDialog } from './CorrectCustomerDialog'
import { CorrectDateDialog } from './CorrectDateDialog'
import { CorrectPriceDialog } from './CorrectPriceDialog'

type Props = { policy: Policy; focusAfterChange: RefObject<HTMLElement | null> }

/** Everything a broker can change once a policy is signed. Dates are corrected next to each coverage. */
export function PolicyChanges({ policy, focusAfterChange }: Props) {
  const shared = { policy, focusAfterChange }
  const { status } = policy
  const isActive = status === 'ACTIVE'
  const isCancelled = status === 'CANCELLED'
  if (status === 'WITHDRAWN') {
    return null
  }
  return (
    <Section id="changes" title="Change this policy">
      <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 1.5 }}>
        <ChangeButton
          {...shared}
          label="Add coverage"
          possible={isActive && missingAddOns(policy).length > 0}
          dialog={(controls) => <AddCoverageDialog {...controls} />}
        />
        <ChangeButton
          {...shared}
          label="Correct sales, type or limit"
          possible={status !== 'AWAITING_SIGNATURE'}
          dialog={(controls) => <CorrectPriceDialog {...controls} />}
        />
        <ChangeButton
          {...shared}
          label="Correct customer"
          possible
          dialog={(controls) => <CorrectCustomerDialog {...controls} />}
        />
        <ChangeButton
          {...shared}
          label="Refund credit"
          possible={
            (isActive || isCancelled || status === 'EXPIRED') && !isZero(policy.account.credit) && !openRefund(policy)
          }
          dialog={(controls) => (
            <ChangeDialog
              {...controls}
              title="Refund the credit"
              path={`/policies/${controls.policy.id}/credit-refund`}
              body={{ version: controls.policy.version }}
              withReason={false}
              confirm={`Refund ${formatMoney(controls.policy.account.credit)}`}
            >
              The whole credit of {formatMoney(controls.policy.account.credit)} goes back to a card. The customer
              chooses which one.{' '}
              {isCancelled
                ? 'It can be another card than last time.'
                : 'Without a refund, the credit lowers the next bill.'}
            </ChangeDialog>
          )}
        />
        <ChangeButton
          {...shared}
          label="Cancel policy"
          possible={isActive}
          dialog={(controls) => <CancelPolicyDialog {...controls} />}
        />
      </Box>
    </Section>
  )
}

/** What a broker can do with one coverage, right next to it. */
export function CoverageChanges({ coverage, policy, focusAfterChange }: Props & { coverage: Coverage }) {
  return (
    <>
      <ChangeButton
        policy={policy}
        focusAfterChange={focusAfterChange}
        label={<ButtonLabel action="Correct date" coverage={coverage} />}
        possible={coverage.canCorrectDate}
        dialog={(controls) => <CorrectDateDialog {...controls} coverage={before(controls.policy, coverage)} />}
      />
      <ChangeButton
        policy={policy}
        focusAfterChange={focusAfterChange}
        label={<ButtonLabel action="Withdraw coverage" coverage={coverage} />}
        possible={policy.status === 'ACTIVE' && coverage.status === 'AWAITING_SIGNATURE'}
        dialog={(controls) => (
          <ChangeDialog
            {...controls}
            title={`Withdraw ${coverage.name}`}
            path={`/coverages/${coverage.id}/withdraw`}
            body={{ version: controls.policy.version }}
            confirm="Withdraw coverage"
          >
            The customer can no longer sign it. Nothing was charged for it.
          </ChangeDialog>
        )}
      />
    </>
  )
}

/** The coverage as it was when the button was pressed. */
function before(policy: Policy, { id }: Coverage): Coverage {
  return policy.coverages.find((coverage) => coverage.id === id)!
}

function ButtonLabel({ action, coverage }: { action: string; coverage: Coverage }) {
  return (
    <>
      {action}
      <Box component="span" sx={visuallyHidden}>{` of ${coverage.name}`}</Box>
    </>
  )
}
