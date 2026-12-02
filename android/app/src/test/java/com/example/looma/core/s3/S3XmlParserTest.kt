package com.example.looma.core.s3

import java.io.IOException
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class S3XmlParserTest {
    @Test
    fun parseListObjectsV2ParsesNamespacedEntriesEntitiesAndContinuationToken() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <ListBucketResult xmlns="http://s3.amazonaws.com/doc/2006-03-01/">
              <Name>notes</Name>
              <IsTruncated>true</IsTruncated>
              <NextContinuationToken>tok+1/2=</NextContinuationToken>
              <Contents>
                <Key>dir/a &amp; b.md</Key>
                <LastModified>2026-05-10T08:00:00.000Z</LastModified>
                <ETag>&quot;abc123&quot;</ETag>
                <Size>42</Size>
              </Contents>
              <Contents>
                <Key></Key>
                <ETag>"ignored"</ETag>
                <Size>1</Size>
              </Contents>
            </ListBucketResult>
        """.trimIndent()

        val page = S3XmlParser.parseListObjectsV2(xml)
        assertTrue(page.isTruncated)
        assertEquals("tok+1/2=", page.nextContinuationToken)
        assertEquals(1, page.objects.size)
        val obj = page.objects.single()
        assertEquals("dir/a & b.md", obj.key)
        assertEquals("abc123", obj.etag)
        assertEquals(42L, obj.sizeBytes)
        assertEquals(Instant.parse("2026-05-10T08:00:00.000Z").toEpochMilli(), obj.lastModifiedMillis)
    }

    @Test
    fun parseListObjectsV2HandlesNonTruncatedResponseAndInvalidRoot() {
        val xml = """
            <ListBucketResult>
              <IsTruncated>false</IsTruncated>
              <NextContinuationToken>   </NextContinuationToken>
              <Contents>
                <Key>plain.md</Key>
                <LastModified>not-a-timestamp</LastModified>
                <ETag>etag-no-quotes</ETag>
                <Size>10</Size>
              </Contents>
            </ListBucketResult>
        """.trimIndent()

        val page = S3XmlParser.parseListObjectsV2(xml)
        assertFalse(page.isTruncated)
        assertNull(page.nextContinuationToken)
        assertEquals(1, page.objects.size)
        assertEquals(0L, page.objects.single().lastModifiedMillis)

        try {
            S3XmlParser.parseListObjectsV2("<Error><Code>AccessDenied</Code></Error>")
            fail("Expected IOException for unexpected root element")
        } catch (_: IOException) {
        }
    }

    @Test
    fun parseErrorExtractsCodeAndMessageAndReturnsNullForInvalidXml() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <Error>
              <Code>NoSuchBucket</Code>
              <Message>Bucket &quot;notes&quot; does not exist</Message>
              <RequestId>req-123</RequestId>
            </Error>
        """.trimIndent()

        val error = S3XmlParser.parseError(xml)
        assertEquals("NoSuchBucket", error?.code)
        assertEquals("Bucket \"notes\" does not exist", error?.message)

        assertNull(S3XmlParser.parseError(""))
        assertNull(S3XmlParser.parseError("<ListBucketResult/>"))
        assertNull(S3XmlParser.parseError("<Error><Code>broken"))
    }

    @Test
    fun parseListObjectsV2HandlesEmptyBucketLargeSizesAndMissingOptionalFields() {
        val emptyPage = S3XmlParser.parseListObjectsV2(
            "<ListBucketResult><IsTruncated>false</IsTruncated></ListBucketResult>",
        )
        assertFalse(emptyPage.isTruncated)
        assertNull(emptyPage.nextContinuationToken)
        assertTrue(emptyPage.objects.isEmpty())

        val largeSize = 5_368_709_120L // 5 GiB > Int.MAX_VALUE
        val xml = """
            <ListBucketResult>
              <IsTruncated>false</IsTruncated>
              <Contents>
                <Key>large.bin</Key>
                <Size>$largeSize</Size>
              </Contents>
              <Contents>
                <Key>minimal.md</Key>
              </Contents>
            </ListBucketResult>
        """.trimIndent()

        val page = S3XmlParser.parseListObjectsV2(xml)
        assertEquals(2, page.objects.size)
        assertEquals("large.bin", page.objects[0].key)
        assertEquals(largeSize, page.objects[0].sizeBytes)
        assertEquals("", page.objects[0].etag)
        assertEquals(0L, page.objects[0].lastModifiedMillis)

        assertEquals("minimal.md", page.objects[1].key)
        assertEquals(0L, page.objects[1].sizeBytes)
    }

    @Test
    fun parseErrorHandlesMissingMessageOrMissingCode() {
        val codeOnly = S3XmlParser.parseError("<Error><Code>SlowDown</Code></Error>")
        assertEquals("SlowDown", codeOnly?.code)
        assertNull(codeOnly?.message)

        val messageOnly = S3XmlParser.parseError("<Error><Message>only message</Message></Error>")
        assertNull(messageOnly?.code)
        assertEquals("only message", messageOnly?.message)
    }
}
