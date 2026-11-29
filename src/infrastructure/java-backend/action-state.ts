import { z } from 'zod';

export const actionStateSchema = z.enum(['proposal', 'prepared', 'applying', 'verified', 'context_pending', 'unknown', 'conflict', 'failed']);
export type ActionState = z.infer<typeof actionStateSchema>;
