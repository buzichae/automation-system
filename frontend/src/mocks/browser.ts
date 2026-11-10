import { setupWorker } from 'msw/browser';
import { env } from '@/config/env';
import { handlers } from './handlers';

/** VITE_USE_MOCK=true 일 때만 main.tsx가 불러온다. 정의되지 않은 요청은 그대로 통과시킨다. */
export function startMockWorker() {
  return setupWorker(...handlers).start({
    onUnhandledFrame: 'bypass',
    serviceWorker: { url: `${env.basePath}/mockServiceWorker.js` },
  });
}
