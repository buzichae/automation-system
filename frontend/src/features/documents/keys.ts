export const documentsKeys = {
  all: ['documents'] as const,
  list: (business: string) => ['documents', 'list', business] as const,
  page: (id: string, page: number, business: string) => ['documents', 'page', id, page, business] as const,
};
