package com.bakaroo.bingo.backend.feature.reporting.export;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bakaroo.bingo.backend.feature.reporting.api.ReportExecutionRequest;
import com.bakaroo.bingo.backend.feature.reporting.api.ReportExecutionResponse;
import com.bakaroo.bingo.backend.feature.reporting.model.ReportCategory;
import com.bakaroo.bingo.backend.feature.reporting.model.ReportColumnDefinition;
import com.bakaroo.bingo.backend.feature.reporting.model.ReportDataType;
import com.bakaroo.bingo.backend.feature.reporting.model.ReportDefinition;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.Test;

class ReportDocumentExporterTest {
    private final ReportDocumentExporter exporter=new ReportDocumentExporter();
    private final ReportDefinition definition=new ReportDefinition("test","Test report","Safe description", ReportCategory.FINANCE,
            List.of(new ReportColumnDefinition("amount","Amount",ReportDataType.DECIMAL,null,false,null)),List.of(),Set.of(),List.of(),Set.of(),Set.of(),Set.of(),Set.of("CSV","XLSX","PDF","PRINT"),Set.of("ADMIN"),Set.of(),null,null,true,366,100,Duration.ofSeconds(30));
    private final ReportExecutionRequest request=new ReportExecutionRequest(Instant.parse("2026-01-01T00:00:00Z"),Instant.parse("2026-01-02T00:00:00Z"),null,"UTC",Map.of(),0,100,null,null,null);
    private final ReportExecutionResponse response=new ReportExecutionResponse("test",Instant.parse("2026-01-02T00:01:00Z"),"UTC",0,100,1,2,Map.of(),List.of(Map.of("amount",new java.math.BigDecimal("12345678901234567890.12"))));

    @Test void xlsxIsAValidZipWorkbookAndKeepsFinancialDecimalText(){
        byte[] bytes=exporter.export("XLSX",definition,response,request,new ReportCsvExporter()).bytes();
        assertTrue(bytes[0]=='P'&&bytes[1]=='K');
        try(var zip=new ZipInputStream(new java.io.ByteArrayInputStream(bytes))){
            java.util.zip.ZipEntry entry;String sheet="";
            while((entry=zip.getNextEntry())!=null)if(entry.getName().equals("xl/worksheets/sheet1.xml"))sheet=new String(zip.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
            assertTrue(sheet.contains("12345678901234567890.12"));
            assertTrue(sheet.contains("<c r=\"A8\""));
            assertTrue(sheet.contains("<c r=\"A9\""));
            assertTrue(sheet.contains("<c r=\"A10\" t=\"inlineStr\""));
        }catch(Exception e){throw new AssertionError(e);}
    }

    @Test void pdfAndPrintViewHaveSafeExpectedFormats(){
        byte[] pdf=exporter.export("PDF",definition,response,request,new ReportCsvExporter()).bytes();
        assertTrue(new String(pdf,0,8,java.nio.charset.StandardCharsets.US_ASCII).startsWith("%PDF-1."));
        String html=new String(exporter.export("PRINT",definition,response,request,new ReportCsvExporter()).bytes(),java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(html.contains("<!doctype html>"));
        assertTrue(html.contains("Safe description"));
    }
}
