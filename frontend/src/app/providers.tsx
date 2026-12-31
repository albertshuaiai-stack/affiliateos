import { useState, type ReactNode } from 'react';
import { QueryClientProvider, type QueryClient } from '@tanstack/react-query';
import { ToastProvider } from '@/components/feedback/Toast';
import { I18nProvider } from '@/i18n/I18nProvider';
import { createQueryClient } from './query-client';

interface AppProvidersProps {
  children: ReactNode;
  /** 测试可注入；生产默认每次挂载创建一个 QueryClient */
  queryClient?: QueryClient;
}

export function AppProviders({ children, queryClient }: AppProvidersProps) {
  const [client] = useState(() => queryClient ?? createQueryClient());
  return (
    <QueryClientProvider client={client}>
      <I18nProvider>
        <ToastProvider>{children}</ToastProvider>
      </I18nProvider>
    </QueryClientProvider>
  );
}
