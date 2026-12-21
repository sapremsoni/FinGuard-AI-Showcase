package com.finguard.document;

import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;

@Service
public class DocumentExport {
    private final StatementImports imports;
    private final FinancialDocuments documents;

    DocumentExport(StatementImports imports, FinancialDocuments documents) {
        this.imports = imports;
        this.documents = documents;
    }

    public Snapshot snapshot(UUID owner) {
        return new Snapshot(imports.export(owner).imports(), documents.export(owner));
    }

    public record Snapshot(List<StatementImports.Job> imports, List<FinancialDocuments.Detail> documents) {}
}
