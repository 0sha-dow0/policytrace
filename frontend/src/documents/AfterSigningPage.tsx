import { useEffect } from 'react'
import Button from '@mui/material/Button'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useParams } from 'react-router'
import { ApiError } from '../api/http'
import { recordId } from '../api/recordId'
import { NotFoundMessage } from '../components/NotFoundMessage'
import { ResultPage } from '../components/ResultPage'
import { RetryAlert } from '../components/RetryAlert'
import { refreshPolicies } from '../policies/policies'
import { PolicyNextStep } from '../policies/PolicyNextStep'
import { useUser } from '../session/UserContext'
import { checkSignature, SIGNATURE_CHECK, type SignatureStatus } from './documents'

const RESULTS: Record<SignatureStatus, { title: string; text: string }> = {
  SIGNED: { title: 'The document is signed', text: 'The signature is saved with the policy.' },
  PENDING: { title: 'The document is not signed yet', text: 'Nothing is charged before it is signed.' },
  DECLINED: { title: 'Signing was declined', text: 'The document was declined in DocuSign. Nothing is charged.' },
  CLOSED: {
    title: 'This document needs no signature any more',
    text: 'The policy was withdrawn or changed in the meantime. Nothing was signed.',
  },
}

/** DocuSign sends people back here. The address proves nothing, so the server asks DocuSign. */
export function AfterSigningPage() {
  const id = recordId(useParams().id)
  return id === null ? <NotFoundPageContent /> : <SignatureResult key={id} documentId={id} />
}

function SignatureResult({ documentId }: { documentId: number }) {
  const client = useQueryClient()
  const isBroker = useUser().role === 'BROKER'
  // A POST, but asking again changes nothing, so it can run when the page opens.
  const check = useQuery({
    queryKey: [SIGNATURE_CHECK, documentId],
    queryFn: () => checkSignature(documentId),
    staleTime: 0,
    gcTime: 0,
    refetchOnWindowFocus: false,
  })
  const { data, error, isFetching } = check

  useEffect(() => {
    if (data) {
      void refreshPolicies(client)
    }
  }, [client, data])

  if (error instanceof ApiError && error.status === 404) {
    return <NotFoundPageContent />
  }
  if (error && !isFetching) {
    return (
      <ResultPage
        title="We could not check the signature"
        more={<RetryAlert error={error} onTryAgain={() => void check.refetch()} />}
      >
        If the document was signed, nothing is lost.
      </ResultPage>
    )
  }
  if (!data) {
    return <ResultPage title="Checking the signature">Asking DocuSign if the document is signed.</ResultPage>
  }
  const { title, text } = RESULTS[data.status]
  return (
    <ResultPage
      title={title}
      more={
        <>
          <PolicyNextStep policyId={data.policyId} />
          {data.status === 'PENDING' && (
            <Button variant="outlined" loading={isFetching} onClick={() => void check.refetch()}>
              {isBroker ? 'Check again' : 'I signed, check again'}
            </Button>
          )}
        </>
      }
    >
      {text}
    </ResultPage>
  )
}

function NotFoundPageContent() {
  return (
    <ResultPage title="Document not found" more={<NotFoundMessage />}>
      {null}
    </ResultPage>
  )
}
