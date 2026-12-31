package com.scarletia.folio.data.local

import androidx.room.TypeConverter
import com.scarletia.folio.domain.model.BookFormat
import com.scarletia.folio.domain.model.DownloadStatus
import com.scarletia.folio.domain.model.LibraryStatus
import com.scarletia.folio.domain.model.MangaEditionMode
import com.scarletia.folio.domain.model.SourceType
import com.scarletia.folio.domain.model.WorkType

class Converters {
    @TypeConverter fun workType(v: String) = WorkType.valueOf(v)
    @TypeConverter fun workType(v: WorkType) = v.name
    @TypeConverter fun mode(v: String) = MangaEditionMode.valueOf(v)
    @TypeConverter fun mode(v: MangaEditionMode) = v.name
    @TypeConverter fun format(v: String) = BookFormat.valueOf(v)
    @TypeConverter fun format(v: BookFormat) = v.name
    @TypeConverter fun source(v: String) = SourceType.valueOf(v)
    @TypeConverter fun source(v: SourceType) = v.name
    @TypeConverter fun status(v: String) = DownloadStatus.valueOf(v)
    @TypeConverter fun status(v: DownloadStatus) = v.name
    @TypeConverter fun lib(v: String) = LibraryStatus.valueOf(v)
    @TypeConverter fun lib(v: LibraryStatus) = v.name
}
