package com.fundaro.zodiac.taurus.utils.pdf;

import org.apache.pdfbox.cos.COSObject;
import org.apache.pdfbox.pdmodel.DefaultResourceCache;
import org.apache.pdfbox.pdmodel.graphics.PDXObject;

/**
 * The resource cache of a document whose pages are drawn once each. PDFBox keeps every image of the document, with its
 * decoded pixels, through soft references until the document is closed: a scanned PDF would keep all its pages in the
 * heap, released only when the heap is full. Fonts and color spaces are still cached, because the pages share them.
 */
public class RenderOnceResourceCache extends DefaultResourceCache {

    @Override
    public void put(COSObject indirect, PDXObject xobject) {
        // Not cached: each page draws its own image once.
    }
}
