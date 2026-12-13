package com.inkleaf.notes;

import java.util.Locale;

/** Office formats that Drive can convert: the upload type and the Google format to convert into. */
final class Office {
    final String type, google;

    private Office(String type, String google) {
        this.type = type;
        this.google = google;
    }

    static Office of(String fileName) {
        String ext = fileName.substring(fileName.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        String openXml = "application/vnd.openxmlformats-officedocument.";
        String doc = "application/vnd.google-apps.document";
        String sheet = "application/vnd.google-apps.spreadsheet";
        String slides = "application/vnd.google-apps.presentation";
        switch (ext) {
            case "docx": return new Office(openXml + "wordprocessingml.document", doc);
            case "doc": return new Office("application/msword", doc);
            case "odt": return new Office("application/vnd.oasis.opendocument.text", doc);
            case "rtf": return new Office("application/rtf", doc);
            case "xlsx": return new Office(openXml + "spreadsheetml.sheet", sheet);
            case "xls": return new Office("application/vnd.ms-excel", sheet);
            case "csv": return new Office("text/csv", sheet);
            case "pptx": return new Office(openXml + "presentationml.presentation", slides);
            case "ppt": return new Office("application/vnd.ms-powerpoint", slides);
            default: return null;
        }
    }
}
