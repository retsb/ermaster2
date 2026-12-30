package org.ermaster2.dialect

import org.ermaster2.model.Diagram
import org.ermaster2.model.Table
import org.ermaster2.model.Txt

actual object ViewColumns {
    actual fun analyze(d: Diagram, view: Table): ViewAnalysis = ViewAnalysis.Failed(Txt.viewColumns.notInBrowser)

    actual fun refresh(d: Diagram, before: Diagram?): Diagram = d
}
