import { Tag } from '../components/Tag'

/** For money that moved while the demo data was loaded, so its day here is part of the story. */
export function DemoTag({ kind }: { kind: 'payment' | 'refund' }) {
  return (
    <div>
      <Tag>Demo {kind}</Tag> Stripe shows another date: the day the demo data was loaded.
    </div>
  )
}
