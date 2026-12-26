import { useState } from 'react'
import Box from '@mui/material/Box'
import Button from '@mui/material/Button'
import Typography from '@mui/material/Typography'
import { Section } from '../components/Section'
import { WithNumber } from '../components/WithNumber'
import { colors, visuallyHidden } from '../theme'
import { DocumentDialog } from './DocumentDialog'
import { signatureText, type PolicyDocument } from './documents'

export function DocumentsSection({ policyId, documents }: { policyId: number; documents: PolicyDocument[] }) {
  return (
    <Section id="documents" title="Documents">
      <Box component="ul" sx={{ listStyle: 'none', m: 0, p: 0, borderTop: `1px solid ${colors.line}` }}>
        {documents.map((document) => (
          <DocumentRow key={document.id} policyId={policyId} document={document} />
        ))}
      </Box>
    </Section>
  )
}

function DocumentRow({ policyId, document }: { policyId: number; document: PolicyDocument }) {
  const [reading, setReading] = useState(false)
  return (
    <Box
      component="li"
      sx={{
        display: 'flex',
        alignItems: 'center',
        justifyContent: 'space-between',
        gap: 2,
        py: 1.75,
        borderBottom: `1px solid ${colors.line}`,
      }}
    >
      <Box>
        <Typography>
          <WithNumber>{document.title}</WithNumber>
        </Typography>
        {document.signature && (
          <Typography variant="body2" color="textSecondary">
            {signatureText(document.signature)}
          </Typography>
        )}
      </Box>
      <Button variant="outlined" onClick={() => setReading(true)}>
        Read
        <Box component="span" sx={visuallyHidden}>{` ${document.title}`}</Box>
      </Button>
      <DocumentDialog
        policyId={policyId}
        documentId={document.id}
        open={reading}
        onClose={() => setReading(false)}
      />
    </Box>
  )
}
