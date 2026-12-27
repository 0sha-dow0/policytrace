import type { CoverageCode } from './policies'

export type AddOn = Exclude<CoverageCode, 'GENERAL_LIABILITY'>

/** What each coverage pays for, in one plain sentence. */
export const coverageHints: Record<CoverageCode, string> = {
  GENERAL_LIABILITY: 'Pays when the business hurts someone or damages their things.',
  HIRED_AUTO: 'Pays for accidents with rented cars, or with cars of employees that are used for work.',
  LIQUOR_LIABILITY: 'Pays for harm caused by guests who were served alcohol.',
}

export const addOns: { code: AddOn; name: string }[] = [
  { code: 'HIRED_AUTO', name: 'Hired and non-owned auto' },
  { code: 'LIQUOR_LIABILITY', name: 'Liquor liability' },
]
