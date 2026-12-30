import { setupServer } from 'msw/node';
import { handlers } from './handlers';

/** MSW（Node 侧拦截 fetch）：仅在测试环境使用；生产构建不包含任何 mock / 测试后门。 */
export const server = setupServer(...handlers);
