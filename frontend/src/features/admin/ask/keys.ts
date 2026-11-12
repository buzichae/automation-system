export const adminAskKeys = {
  knowledge: () => ['admin', 'ask', 'knowledge'] as const,
  questions: () => ['admin', 'ask', 'questions'] as const,
  job: (jobId: string) => ['admin', 'ask', 'job', jobId] as const,
};
