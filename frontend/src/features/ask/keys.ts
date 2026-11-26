export const askKeys = {
  all: ['ask'] as const,
  examples: (business: string) => ['ask', 'examples', business] as const,
};
