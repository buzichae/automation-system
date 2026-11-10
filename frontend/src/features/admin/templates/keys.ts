export const templatesKeys = {
  all: ['admin', 'templates'] as const,
  list: (business: string) => ['admin', 'templates', 'list', business] as const,
};
