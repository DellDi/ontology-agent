'use client';

import { useCallback, useEffect, useMemo, useRef } from 'react';
import { formatShanghaiTime } from '@/lib/format-datetime';
import { useRouter } from 'next/navigation';
import type { ReactNode } from 'react';

import type { AiRuntimeProjection } from '@/application/ai-runtime';
import { buildConversationViewModel } from '@/application/analysis-message-projection/conversation-view-model';
import type { AnalysisExecutionStreamReadModel } from '@/application/analysis-execution/stream-use-cases';
import type { AnalysisUiMessageProjectionStreamCursor } from '@/domain/analysis-message-projection/models';
import type { AnalysisConclusionReadModel } from '@/domain/analysis-result/models';
import type { OntologyVersionBinding } from '@/domain/ontology/version-binding';

import { Button } from '@/components/ui/button';
import { StatusBanner } from '@/app/_components/status-banner';

import {
  makeAnalysisStreamEventMerger,
  useAnalysisExecutionStream,
} from '../_hooks/use-analysis-execution-stream';
import { useAnalysisProjectionState } from '../_hooks/use-analysis-projection-state';

import {
  AnalysisConversationShell,
  type ChatTurn,
} from './analysis-conversation-shell';
import type { DetailDrawerType } from './analysis-detail-drawer';
import { AnalysisDiagnosticsPanel } from './analysis-diagnostics-panel';
import { AnalysisExecutionStreamPanel } from './analysis-execution-stream-panel';

// 抽离以便 tests 与外部模块复用
export const PROCESS_BOARD_STORAGE_KEY_PREFIX = 'analysis-process-board-open-v2';

export function buildProcessBoardStorageKey(ownerUserId: string) {
  return `${PROCESS_BOARD_STORAGE_KEY_PREFIX}:${ownerUserId}`;
}

export function shouldRestoreProcessBoardOpenState(persistedValue: string | null) {
  return persistedValue === '1';
}

export function shouldCloseProcessBoardOnKeydown(key: string) {
  return key === 'Escape';
}

type AnalysisExecutionLiveShellProps = {
  sessionId: string;
  executionId: string;
  ownerUserId: string;
  initialReadModel: AnalysisExecutionStreamReadModel;
  initialConclusionReadModel: AnalysisConclusionReadModel | null;
  initialProjection?: AiRuntimeProjection | null;
  resumeCursor?: AnalysisUiMessageProjectionStreamCursor | null;
  enableLiveStream?: boolean;
  planAssumptions?: string[];
  ontologyVersionBinding?: OntologyVersionBinding | null;
  questionText: string;
  intentLabel?: string;
  ontologyVersionBadge?: string;
  followUpLabel?: string;
  candidateFactors?: readonly { key: string; label: string }[];
  turns: ChatTurn[];
  activeTurnKey: string;
  turnDrawerContents?: Record<
    string,
    Partial<Record<Exclude<DetailDrawerType, null>, ReactNode>>
  >;
  suggestions?: string[];
  readOnlySelection?: boolean;
};

export function AnalysisExecutionLiveShell({
  sessionId,
  executionId,
  initialReadModel,
  initialConclusionReadModel,
  initialProjection,
  resumeCursor,
  enableLiveStream = true,
  planAssumptions,
  questionText,
  intentLabel,
  ontologyVersionBadge,
  followUpLabel,
  candidateFactors,
  turns,
  activeTurnKey,
  turnDrawerContents = {},
  suggestions,
  readOnlySelection,
}: AnalysisExecutionLiveShellProps) {
  const router = useRouter();

  // 1) canonical events 与 projection（reset 已经迁入 effect 内部）
  const { events, setEvents, projection } = useAnalysisProjectionState({
    sessionId,
    executionId,
    initialEvents: initialReadModel.events,
    fallbackConclusion: initialConclusionReadModel,
    initialProjection,
    hasReceivedLiveEvents: false, // 由下方覆盖
  });

  // 2) SSE 订阅 + 重连
  const onEvent = useMemo(
    () => makeAnalysisStreamEventMerger(setEvents, { sessionId, executionId }),
    [setEvents, sessionId, executionId],
  );
  const { hasReceivedLiveEvents, streamConnectionIssue, reconnect } =
    useAnalysisExecutionStream({
      sessionId,
      executionId,
      resumeCursor,
      enabled: enableLiveStream,
      onEvent,
    });

  // 已收到 live 事件后，优先使用本地重建的 projection，避免回退到旧 initialProjection
  const liveProjection = useMemo(() => projection, [projection]);

  // 3) view model 派生（保留原 selector）
  const conclusionCauseIds = useMemo(
    () => initialConclusionReadModel?.causes?.map((cause) => cause.id) ?? [],
    [initialConclusionReadModel],
  );

  const conversationViewModel = useMemo(
    () =>
      buildConversationViewModel({
        questionText,
        intentLabel,
        ontologyVersion: ontologyVersionBadge,
        followUpLabel,
        projection: hasReceivedLiveEvents
          ? liveProjection
          : (initialProjection ?? liveProjection),
        events,
        hasConnectionIssue: !!streamConnectionIssue,
        planAssumptions,
        candidateFactors,
        conclusionCauseIds,
      }),
    [
      questionText,
      intentLabel,
      ontologyVersionBadge,
      followUpLabel,
      hasReceivedLiveEvents,
      liveProjection,
      initialProjection,
      events,
      streamConnectionIssue,
      planAssumptions,
      candidateFactors,
      conclusionCauseIds,
    ],
  );

  const handleManualRefresh = useCallback(() => {
    router.refresh();
  }, [router]);

  // 执行由流转为终态时刷新服务端聚合：快照结论、追问入口（canFollowUp）等
  // 仅由 SSR 提供的数据在事件流内不会自行到达，需要一次 router.refresh()。
  const assistantStatus = conversationViewModel.assistantMessage.status;
  const prevStatusRef = useRef(assistantStatus);
  useEffect(() => {
    const previous = prevStatusRef.current;
    prevStatusRef.current = assistantStatus;
    const becameTerminal =
      previous !== 'completed' &&
      previous !== 'failed' &&
      (assistantStatus === 'completed' || assistantStatus === 'failed');
    if (becameTerminal) {
      router.refresh();
    }
  }, [assistantStatus, router]);

  // 终态对账：live 已到终态但 SSR 侧状态仍非终态时，说明上一轮 refresh 未落地
  // （RSC 请求被中止或返回旧快照）——周期性补刷直到服务端聚合追平。
  const liveIsTerminal =
    assistantStatus === 'completed' || assistantStatus === 'failed';
  const serverStatus = initialReadModel.currentStatus;
  const serverIsTerminal =
    serverStatus === 'completed' || serverStatus === 'failed';
  useEffect(() => {
    if (!liveIsTerminal || serverIsTerminal) {
      return;
    }
    let attempts = 0;
    const timer = window.setInterval(() => {
      attempts += 1;
      router.refresh();
      if (attempts >= 15) {
        window.clearInterval(timer);
      }
    }, 2000);
    return () => window.clearInterval(timer);
  }, [liveIsTerminal, serverIsTerminal, router]);

  // 4) 抽屉内容拼装：当前执行轮合并诊断信息（失败态入口用）
  const { diagnostics } = conversationViewModel.assistantMessage;
  const mergedTurnDrawerContents: Record<
    string,
    Partial<Record<Exclude<DetailDrawerType, null>, ReactNode>>
  > = {
    ...turnDrawerContents,
    [activeTurnKey]: {
      ...(turnDrawerContents[activeTurnKey] ?? {}),
      'execution-log': (
        <AnalysisExecutionStreamPanel events={events} variant="side-sheet" />
      ),
      diagnostics: (
        <AnalysisDiagnosticsPanel
          timelineBlocks={diagnostics.timelineBlocks}
          processBoardBlocks={diagnostics.processBoardBlocks}
          renderErrors={diagnostics.renderErrors}
          otherBlocks={diagnostics.otherBlocks}
          eventCount={diagnostics.eventCount}
          lastSequence={diagnostics.lastSequence}
          executionId={diagnostics.executionId}
          candidateValidation={diagnostics.candidateValidation}
        />
      ),
    },
  };

  return (
    <>
      {streamConnectionIssue ? (
        <div className="mx-auto mt-4 max-w-[860px] px-4">
          <StatusBanner
            tone="warning"
            title="实时连接已中断"
            action={
              <div className="flex flex-wrap gap-2">
                <Button
                  variant="outline"
                  size="sm"
                  onClick={reconnect}
                  type="button"
                  data-testid="analysis-live-stream-reconnect"
                >
                  重新连接
                </Button>
                <Button
                  variant="ghost"
                  size="sm"
                  onClick={handleManualRefresh}
                  type="button"
                  data-testid="analysis-live-stream-refresh"
                >
                  手动刷新
                </Button>
              </div>
            }
          >
            <p>{streamConnectionIssue.message}</p>
            <p className="mt-1 text-xs text-muted-foreground">
              出现时间：{formatLocalTime(streamConnectionIssue.occurredAt)}
              {streamConnectionIssue.detail
                ? ` · 细节：${streamConnectionIssue.detail}`
                : ''}
            </p>
          </StatusBanner>
        </div>
      ) : null}
      <AnalysisConversationShell
        sessionId={sessionId}
        readOnlySelection={readOnlySelection}
        suggestions={suggestions}
        turnDrawerContents={mergedTurnDrawerContents}
        turns={turns}
        viewModel={conversationViewModel}
      />
    </>
  );
}

function formatLocalTime(iso: string) {
  return formatShanghaiTime(iso);
}
