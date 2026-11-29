package com.dip3.ontologyagent.easyv.internal.application;

public interface EasyVApplicationRenamePort {
  record Target(String appId, String userId, String spaceId, String teamId) {}
  record Preview(String beforeName, String afterName, String sourceVersion) {}

  Preview prepare(Target target, String name);

  /** Returns the observed source name after committing, or after checking a previous attempt. */
  String apply(Target target, Preview preview, boolean recovery);
}
