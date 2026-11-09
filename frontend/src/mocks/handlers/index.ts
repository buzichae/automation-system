import { adminUserHandlers } from './admin-users';
import { authHandlers } from './auth';
import { masterHandlers } from './master';

export const handlers = [...authHandlers, ...masterHandlers, ...adminUserHandlers];
