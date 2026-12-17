package com.bakaroo.bingo.backend.feature.reporting.export;

import com.bakaroo.bingo.backend.feature.reporting.api.ReportExecutionRequest;
import com.bakaroo.bingo.backend.feature.reporting.api.ReportExecutionResponse;
import com.bakaroo.bingo.backend.feature.reporting.model.ReportColumnDefinition;
import com.bakaroo.bingo.backend.feature.reporting.model.ReportDataType;
import com.bakaroo.bingo.backend.feature.reporting.model.ReportDefinition;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.springframework.stereotype.Component;

/** Dependency-free OOXML and printable/PDF documents over the same authorized, masked result set. */
@Component
public class ReportDocumentExporter {
    public Exported export(String format, ReportDefinition definition, ReportExecutionResponse response,
            ReportExecutionRequest request, ReportCsvExporter csv) {
        return switch (format.toUpperCase()) {
            case "CSV" -> new Exported(csv.export(definition,response,request),"text/csv;charset=UTF-8","csv");
            case "XLSX" -> new Exported(xlsx(definition,response,request),"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet","xlsx");
            case "PDF" -> new Exported(pdf(definition,response,request),"application/pdf","pdf");
            case "PRINT" -> new Exported(html(definition,response,request).getBytes(StandardCharsets.UTF_8),"text/html;charset=UTF-8","html");
            default -> throw new IllegalArgumentException("Unsupported report export format");
        };
    }

    private byte[] xlsx(ReportDefinition d,ReportExecutionResponse r,ReportExecutionRequest q) {
        try {
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            try(ZipOutputStream zip=new ZipOutputStream(bytes,StandardCharsets.UTF_8)) {
                entry(zip,"[Content_Types].xml","<?xml version=\"1.0\" encoding=\"UTF-8\"?><Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/><Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/></Types>");
                entry(zip,"_rels/.rels","<?xml version=\"1.0\" encoding=\"UTF-8\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>");
                entry(zip,"xl/workbook.xml","<?xml version=\"1.0\" encoding=\"UTF-8\"?><workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"><sheets><sheet name=\"Report\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>");
                entry(zip,"xl/_rels/workbook.xml.rels","<?xml version=\"1.0\" encoding=\"UTF-8\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/></Relationships>");
                StringBuilder sheet=new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?><worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>");
                int row=1;
                for(String[] meta:metadata(d,r,q)) { sheet.append("<row r=\"").append(row).append("\">"); cell(sheet,1,row,meta[0],false);cell(sheet,2,row,meta[1],false);sheet.append("</row>");row++; }
                sheet.append("<row r=\"").append(row).append("\">");
                for(int i=0;i<d.columns().size();i++)cell(sheet,i+1,row,d.columns().get(i).label(),false);
                sheet.append("</row>");row++;
                for(Map<String,Object> values:r.rows()) {
                    sheet.append("<row r=\"").append(row).append("\">");
                    for(int i=0;i<d.columns().size();i++) {
                        ReportColumnDefinition col=d.columns().get(i);
                        Object value=col.sensitive()?"[REDACTED]":values.get(col.key());
                        String text=value==null?"":String.valueOf(value);
                        boolean numeric=value instanceof Number && (col.dataType()==ReportDataType.INTEGER || col.dataType()==ReportDataType.DECIMAL || col.dataType()==ReportDataType.CURRENCY)
                                && !exceedsExcelPrecision(text);
                        cell(sheet,i+1,row,text,numeric);
                    }
                    sheet.append("</row>");row++;
                }
                sheet.append("</sheetData></worksheet>");
                entry(zip,"xl/worksheets/sheet1.xml",sheet.toString());
            }
            return bytes.toByteArray();
        } catch(Exception e) { throw new IllegalStateException("Unable to generate XLSX report",e); }
    }

    private void cell(StringBuilder out,int column,int row,String value,boolean numeric) {
        String ref=columnName(column)+row;
        String clean=value.length()>32767?value.substring(0,32767):value;
        if(numeric) out.append("<c r=\"").append(ref).append("\" t=\"n\"><v>").append(xml(clean)).append("</v></c>");
        else out.append("<c r=\"").append(ref).append("\" t=\"inlineStr\"><is><t xml:space=\"preserve\">").append(xml(clean)).append("</t></is></c>");
    }

    private boolean exceedsExcelPrecision(String value) {
        String digits=value.replaceAll("[^0-9]", "");
        int firstSignificant=0;
        while(firstSignificant<digits.length() && digits.charAt(firstSignificant)=='0') firstSignificant++;
        digits=digits.substring(firstSignificant);
        return digits.length()>15;
    }

    private byte[] pdf(ReportDefinition d,ReportExecutionResponse r,ReportExecutionRequest q) {
        if(r.rows().size()>10_000) throw new IllegalArgumentException("PDF exports are limited to 10000 rows; use CSV or XLSX");
        List<String> lines=new ArrayList<>();
        for(String[] pair:metadata(d,r,q))lines.add(pair[0]+": "+pair[1]);
        lines.add(""); lines.add(String.join(" | ",d.columns().stream().map(ReportColumnDefinition::label).toList()));
        for(Map<String,Object> row:r.rows()) {
            List<String> cells=new ArrayList<>();
            for(ReportColumnDefinition c:d.columns()) cells.add(String.valueOf(c.sensitive()?"[REDACTED]":row.getOrDefault(c.key(),"")));
            String line=String.join(" | ",cells);
            for(int start=0;start<line.length();start+=110)lines.add(line.substring(start,Math.min(start+110,line.length())));
        }
        List<List<String>> pages=new ArrayList<>();
        for(int i=0;i<lines.size();i+=48)pages.add(lines.subList(i,Math.min(i+48,lines.size())));
        return buildPdf(pages);
    }

    private byte[] buildPdf(List<List<String>> pages) {
        try {
            List<byte[]> objects=new ArrayList<>();
            int pageCount=pages.size();
            objects.add(null); objects.add(null);
            objects.add("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>".getBytes(StandardCharsets.US_ASCII));
            List<Integer> pageIds=new ArrayList<>();
            for(int i=0;i<pageCount;i++) {
                int contentId=objects.size()+1, pageId=contentId+1; pageIds.add(pageId);
                StringBuilder stream=new StringBuilder("BT /F1 9 Tf 36 756 Td 12 TL\n");
                for(String line:pages.get(i))stream.append('(').append(pdfText(line)).append(") Tj T*\n");
                stream.append("ET"); byte[] content=stream.toString().getBytes(StandardCharsets.ISO_8859_1);
                objects.add(("<< /Length "+content.length+" >>\nstream\n"+stream+"\nendstream").getBytes(StandardCharsets.ISO_8859_1));
                objects.add(("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Resources << /Font << /F1 3 0 R >> >> /Contents "+contentId+" 0 R >>").getBytes(StandardCharsets.US_ASCII));
            }
            String kids=pageIds.stream().map(id->id+" 0 R").collect(java.util.stream.Collectors.joining(" "));
            objects.set(0,"<< /Type /Catalog /Pages 2 0 R >>".getBytes(StandardCharsets.US_ASCII));
            objects.set(1,("<< /Type /Pages /Kids ["+kids+"] /Count "+pageCount+" >>").getBytes(StandardCharsets.US_ASCII));
            ByteArrayOutputStream out=new ByteArrayOutputStream(); out.write("%PDF-1.4\n".getBytes(StandardCharsets.US_ASCII));
            List<Integer> offsets=new ArrayList<>();
            for(int i=0;i<objects.size();i++){offsets.add(out.size());out.write((i+1+" 0 obj\n").getBytes(StandardCharsets.US_ASCII));out.write(objects.get(i));out.write("\nendobj\n".getBytes(StandardCharsets.US_ASCII));}
            int xref=out.size();out.write(("xref\n0 "+(objects.size()+1)+"\n0000000000 65535 f \n").getBytes(StandardCharsets.US_ASCII));
            for(int offset:offsets)out.write(String.format(java.util.Locale.ROOT,"%010d 00000 n \n",offset).getBytes(StandardCharsets.US_ASCII));
            out.write(("trailer\n<< /Size "+(objects.size()+1)+" /Root 1 0 R >>\nstartxref\n"+xref+"\n%%EOF").getBytes(StandardCharsets.US_ASCII));
            return out.toByteArray();
        } catch(Exception e){throw new IllegalStateException("Unable to generate PDF report",e);}
    }

    private String html(ReportDefinition d,ReportExecutionResponse r,ReportExecutionRequest q) {
        StringBuilder html=new StringBuilder("<!doctype html><html><head><meta charset=\"utf-8\"><title>").append(escape(d.name())).append("</title><style>body{font:14px Arial;margin:2rem}table{border-collapse:collapse;width:100%}th,td{border:1px solid #bbb;padding:.4rem;text-align:left}th{background:#eee}@media print{button{display:none}}</style></head><body><button onclick=\"window.print()\">Print</button><h1>").append(escape(d.name())).append("</h1><p>").append(escape(d.description())).append("</p><p>Period: ").append(escape(q.from().toString())).append(" — ").append(escape(q.to().toString())).append(" (exclusive); timezone: ").append(escape(r.reportingTimezone())).append("; generated: ").append(escape(r.generatedAt().toString())).append("</p><dl>");
        for(String[] pair:metadata(d,r,q))html.append("<dt>").append(escape(pair[0])).append("</dt><dd>").append(escape(pair[1])).append("</dd>");
        html.append("</dl><table><thead><tr>");for(ReportColumnDefinition c:d.columns())html.append("<th>").append(escape(c.label())).append("</th>");html.append("</tr></thead><tbody>");
        for(Map<String,Object> row:r.rows()){html.append("<tr>");for(ReportColumnDefinition c:d.columns())html.append("<td>").append(escape(String.valueOf(c.sensitive()?"[REDACTED]":row.getOrDefault(c.key(),"")))).append("</td>");html.append("</tr>");}
        return html.append("</tbody></table></body></html>").toString();
    }

    private List<String[]> metadata(ReportDefinition d,ReportExecutionResponse r,ReportExecutionRequest q) {
        List<String[]> values=new ArrayList<>();values.add(new String[]{"Report name",d.name()});values.add(new String[]{"Description",d.description()});values.add(new String[]{"Reporting period from",q.from().toString()});values.add(new String[]{"Reporting period to (exclusive)",q.to().toString()});values.add(new String[]{"Reporting timezone",r.reportingTimezone()});values.add(new String[]{"Generated at",r.generatedAt().toString()});values.add(new String[]{"Data as of",r.generatedAt().toString()});
        if(q.groupBy()!=null)values.add(new String[]{"Grouped by",q.groupBy()});
        q.filters().forEach((key,value)->values.add(new String[]{"Filter: "+key,value}));r.summary().forEach((key,value)->values.add(new String[]{"Summary: "+key,String.valueOf(value)}));return values;
    }
    private void entry(ZipOutputStream zip,String name,String content)throws Exception{zip.putNextEntry(new ZipEntry(name));zip.write(content.getBytes(StandardCharsets.UTF_8));zip.closeEntry();}
    private String columnName(int n){StringBuilder s=new StringBuilder();while(n>0){int rem=(n-1)%26;s.insert(0,(char)('A'+rem));n=(n-1)/26;}return s.toString();}
    private String xml(String s){return s.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;").replace("'","&apos;");}
    private String escape(String s){return xml(s);}
    private String pdfText(String s){String ascii=s.replaceAll("[^\\x20-\\x7E]","?");return ascii.replace("\\","\\\\").replace("(","\\(").replace(")","\\)");}
    public record Exported(byte[] bytes,String contentType,String extension){}
}
