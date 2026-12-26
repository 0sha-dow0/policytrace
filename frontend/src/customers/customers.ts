import { queryOptions, useQueryClient } from '@tanstack/react-query'
import { apiGet, apiPost } from '../api/http'
import { untilAwake } from '../api/untilAwake'
import { useAction } from '../api/useAction'

export type BusinessType = 'SHOP' | 'BAKERY' | 'RESTAURANT'

export type NewCustomer = {
  businessName: string
  businessType: BusinessType | null
  annualSales: string
  contactEmail: string
}

export type Customer = NewCustomer & { id: number; businessType: BusinessType }

export const businessTypes: { value: BusinessType; label: string }[] = [
  { value: 'SHOP', label: 'Shop' },
  { value: 'BAKERY', label: 'Bakery' },
  { value: 'RESTAURANT', label: 'Restaurant' },
]

export function businessTypeName(type: BusinessType): string {
  return businessTypes.find((option) => option.value === type)?.label ?? type
}

export const customersQuery = queryOptions({
  queryKey: ['customers'],
  queryFn: ({ signal }) => untilAwake((attempt) => apiGet<Customer[]>('/customers', attempt), signal),
  staleTime: 0,
})

export function useCreateCustomer(onCreated: (customer: Customer) => void) {
  const client = useQueryClient()
  return useAction({
    mutationFn: (customer: NewCustomer) => apiPost<Customer>('/customers', customer),
    onSuccess: async (created) => {
      await client.cancelQueries(customersQuery)
      client.setQueryData(customersQuery.queryKey, (before) => before && [created, ...before])
      onCreated(created)
    },
    // Without an answer the customer may exist after all. The list shows it then.
    onSettled: () => void client.invalidateQueries(customersQuery),
  })
}
