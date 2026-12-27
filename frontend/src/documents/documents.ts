import { apiPost } from '../api/http'
import { formatTime } from '../format/dates'
import type { PolicyStatus } from '../policies/policies'

export type SignatureStatus = 'PENDING' | 'SIGNED' | 'DECLINED' | 'CLOSED'

export type Signature = {
  status: SignatureStatus
  method: 'DOCUSIGN' | 'PAPER' | 'DEMO'
  signedAt: string | null
}

export type PolicyDocument = {
  id: number
  type: string
  title: string
  /** The added coverage it is about, or null when it is about the whole policy. */
  coverageName: string | null
  /** Null for documents that need no signature. */
  signature: Signature | null
}

export type SignatureCheck = { status: SignatureStatus; policyId: number; policyStatus: PolicyStatus }

/** No address when DocuSign already has the signature, for example from someone who closed the tab after signing. */
export type SigningStart = { status: 'PENDING'; url: string } | { status: 'SIGNED'; url: null }

export function startSigning(documentId: number): Promise<SigningStart> {
  return apiPost(`/documents/${documentId}/sign`)
}

/** Where the page after signing keeps what DocuSign said. */
export const SIGNATURE_CHECK = 'signature-check'

/** Makes the server ask DocuSign. Asking more than once changes nothing. */
export function checkSignature(documentId: number): Promise<SignatureCheck> {
  return apiPost(`/documents/${documentId}/refresh-signature`)
}

export function waitsForSignature({ signature }: PolicyDocument): boolean {
  return signature?.status === 'PENDING' || signature?.status === 'DECLINED'
}

export function signatureText({ status, method, signedAt }: Signature): string {
  switch (status) {
    case 'PENDING':
      return 'Not signed yet'
    case 'DECLINED':
      return 'The customer declined to sign'
    case 'CLOSED':
      return 'No longer needs a signature'
    case 'SIGNED': {
      const how = { DOCUSIGN: 'Signed in DocuSign', PAPER: 'Signed on paper (simulated)', DEMO: 'Signed (simulated)' }
      return signedAt ? `${how[method]}, ${formatTime(signedAt)}` : how[method]
    }
  }
}
