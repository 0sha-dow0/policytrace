/** Text with a policy number in it, which never breaks at its hyphen. */
export function WithNumber({ children }: { children: string }) {
  return children.split(/(\bGL-\d+)/).map((part, index) =>
    index % 2 === 1 ? (
      <span key={index} style={{ whiteSpace: 'nowrap' }}>
        {part}
      </span>
    ) : (
      part
    ),
  )
}
