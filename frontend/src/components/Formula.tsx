/** A calculation written by the server. If it does not fit on one line, it breaks before the result. */
export function Formula({ children }: { children: string }) {
  const [calculation, result] = children.split(/ (?== )/)
  return (
    <>
      <span style={{ display: 'inline-block' }}>{calculation}</span>{' '}
      {result && <span style={{ display: 'inline-block' }}>{result}</span>}
    </>
  )
}
