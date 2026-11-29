import { z } from 'zod';
import { actionStateSchema } from './action-state';

export const applicationRenameSchema = z.object({
  actionId: z.string().min(1),
  appId: z.string().min(1),
  beforeName: z.string().nullable(),
  afterName: z.string().min(1),
  status: actionStateSchema.exclude(['proposal', 'context_pending']),
  error: z.string().nullable(),
}).strict();

export type ApplicationRename = z.infer<typeof applicationRenameSchema>;

export async function readLatestApplicationRename(url: string, appId: string) {
  const response = await fetch(url, { cache: 'no-store' });
  return response.status === 204 ? undefined : parseResponse(response, { appId });
}

export async function requestApplicationRename(url: string, expected: { appId: string; name: string; actionId?: string }, body?: object) {
  const response = await fetch(url, {
    method: 'POST', cache: 'no-store',
    headers: body ? { 'content-type': 'application/json' } : undefined,
    body: body ? JSON.stringify(body) : undefined,
  });
  return parseResponse(response, expected);
}

async function parseResponse(response: Response, expected: { appId: string; name?: string; actionId?: string }) {
  const result: unknown = await response.json();
  if (!response.ok) {
    const failure = z.object({ error: z.string() }).safeParse(result);
    throw new Error(failure.success ? failure.data.error : '改名请求未完成，请查看服务状态。');
  }
  const parsed = applicationRenameSchema.safeParse(result);
  if (!parsed.success || parsed.data.appId !== expected.appId || (expected.name !== undefined && parsed.data.afterName !== expected.name)
      || (expected.actionId && parsed.data.actionId !== expected.actionId)) {
    throw new Error('改名结果与当前应用或请求名称不一致。');
  }
  return parsed.data;
}
