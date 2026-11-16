import { adminUserHandlers } from './admin-users';
import { askHandlers } from './ask';
import { authHandlers } from './auth';
import { courseHandlers } from './courses';
import { documentHandlers } from './documents';
import { importHandlers } from './imports';
import { templateHandlers } from './templates';
import { masterHandlers } from './master';
import { taskHandlers } from './tasks';

export const handlers = [...authHandlers, ...masterHandlers, ...adminUserHandlers, ...taskHandlers, ...askHandlers, ...courseHandlers, ...documentHandlers, ...importHandlers, ...templateHandlers];
