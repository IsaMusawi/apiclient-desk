# Project Structure: apiclient

```text
apiclient/
├── scripts/
│   ├── run.bat
│   └── run.sh
├── src/
│   ├── assembly/
│   │   └── dist.xml
│   ├── main/
│   │   ├── java/
│   │   │   └── com/
│   │   │       └── apiclient/
│   │   │           ├── automation/
│   │   │           │   ├── AssertionRule.java
│   │   │           │   ├── AutomationEvaluator.java
│   │   │           │   ├── ChainRunConfig.java
│   │   │           │   ├── ChainRunner.java
│   │   │           │   ├── ChainRunReport.java
│   │   │           │   ├── RuntimeVariableScope.java
│   │   │           │   └── VariableExtractor.java
│   │   │           ├── core/
│   │   │           │   ├── AppSettings.java
│   │   │           │   ├── BodyType.java
│   │   │           │   ├── CoreRequestEngine.java
│   │   │           │   ├── HttpMethod.java
│   │   │           │   ├── HttpRequestData.java
│   │   │           │   ├── HttpResponseData.java
│   │   │           │   └── KeyValuePair.java
│   │   │           ├── io/
│   │   │           │   ├── CollectionJsonCodec.java
│   │   │           │   ├── CollectionPortModel.java
│   │   │           │   ├── CurlExporter.java
│   │   │           │   ├── CurlParser.java
│   │   │           │   └── FormatLookup.java
│   │   │           ├── security/
│   │   │           │   ├── AuthApplier.java
│   │   │           │   ├── AuthConfig.java
│   │   │           │   ├── AuthType.java
│   │   │           │   ├── OAuth2Client.java
│   │   │           │   ├── OsSecretStore.java
│   │   │           │   ├── ReportSanitizer.java
│   │   │           │   └── SecretStore.java
│   │   │           ├── storage/
│   │   │           │   ├── ApiCollection.java
│   │   │           │   ├── CollectionFolder.java
│   │   │           │   ├── CollectionRepository.java
│   │   │           │   ├── EnvironmentProfile.java
│   │   │           │   ├── HistoryEntry.java
│   │   │           │   ├── HistoryRepository.java
│   │   │           │   ├── JsonAtomicStore.java
│   │   │           │   ├── SavedRequest.java
│   │   │           │   ├── VariableResolver.java
│   │   │           │   ├── WorkspacePaths.java
│   │   │           │   └── WorkspaceState.java
│   │   │           ├── stress/
│   │   │           │   ├── MetricsSnapshot.java
│   │   │           │   ├── StressMetricsCollector.java
│   │   │           │   ├── StressReportExporter.java
│   │   │           │   ├── StressTestConfig.java
│   │   │           │   └── StressTestOrchestrator.java
│   │   │           ├── ui/
│   │   │           │   ├── AuthPanel.java
│   │   │           │   ├── Base64ToolDialog.java
│   │   │           │   ├── ChainRunnerPanel.java
│   │   │           │   ├── CollectionIoHelper.java
│   │   │           │   ├── CurlDialog.java
│   │   │           │   ├── EnvironmentDialog.java
│   │   │           │   ├── KeyValueTableModel.java
│   │   │           │   ├── MainFrame.java
│   │   │           │   ├── RequestTabPanel.java
│   │   │           │   ├── ResponseFormatter.java
│   │   │           │   ├── SettingsDialog.java
│   │   │           │   ├── StressTestPanel.java
│   │   │           │   ├── VariableCompletionProvider.java
│   │   │           │   └── WorkspaceBridgeFactory.java
│   │   │           └── App.java
│   │   └── resources/
│   │       └── simplelogger.properties
│   └── test/
│       └── java/
│           └── com/
│               └── apiclient/
├── .gitignore
├── apiclient_structure.md
├── build.bat
├── LICENSE
├── pom.xml
├── README.md
└── THIRD_PARTY_NOTICES.txt
```

**Ringkasan:** 19 folder, 68 file disertakan.
