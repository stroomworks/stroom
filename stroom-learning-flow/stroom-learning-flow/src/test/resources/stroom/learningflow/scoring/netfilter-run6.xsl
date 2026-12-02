<?xml version="1.0" encoding="UTF-8"?>
<!-- The netfilter translation learned in the sixth run (2 December 2026), trimmed to the parts this test
     needs: its event time, system and generator are left out, and its Network element is as it was. A rule
     that does not contain DROP, REJECT included, becomes Permit. -->
<xsl:stylesheet version="2.0"
                xmlns:xsl="http://www.w3.org/1999/XSL/Transform"
                xmlns:xs="http://www.w3.org/2001/XMLSchema"
                xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                xmlns:stroom="stroom"
                xpath-default-namespace="records:2"
                exclude-result-prefixes="xs stroom"><xsl:mode xmlns:xsl="http://www.w3.org/1999/XSL/Transform" on-multiple-match="fail"/>

  <xsl:template match="/">
    <Events xmlns="event-logging:3" xsi:schemaLocation="event-logging:3 file://event-logging-v4.1.0.xsd" Version="4.1.0">
      <xsl:apply-templates select="records/record"/>
    </Events>
  </xsl:template>

  <xsl:template match="record" xmlns="event-logging:3">
    <xsl:variable name="host" select="normalize-space(data[@name='host'][1]/@value)"/>
    <xsl:variable name="rule" select="normalize-space(data[@name='rule'][1]/@value)"/>
    <xsl:variable name="src" select="normalize-space(data[@name='SRC'][1]/@value)"/>
    <xsl:variable name="dst" select="normalize-space(data[@name='DST'][1]/@value)"/>
    <xsl:variable name="spt" select="normalize-space(data[@name='SPT'][1]/@value)"/>
    <xsl:variable name="dpt" select="normalize-space(data[@name='DPT'][1]/@value)"/>
    <Event>
      <EventSource>
        <Device>
          <HostName><xsl:value-of select="$host"/></HostName>
        </Device>
      </EventSource>
      <EventDetail>
        <TypeId><xsl:value-of select="$rule"/></TypeId>
        <Network>
          <xsl:variable name="body">
            <Source>
              <Device>
                <IPAddress><xsl:value-of select="$src"/></IPAddress>
                <xsl:if test="$spt != ''">
                  <Port><xsl:value-of select="$spt"/></Port>
                </xsl:if>
              </Device>
            </Source>
            <xsl:if test="$dst != ''">
              <Destination>
                <Device>
                  <IPAddress><xsl:value-of select="$dst"/></IPAddress>
                  <xsl:if test="$dpt != ''">
                    <Port><xsl:value-of select="$dpt"/></Port>
                  </xsl:if>
                </Device>
              </Destination>
            </xsl:if>
            <Rule><xsl:value-of select="$rule"/></Rule>
          </xsl:variable>
          <xsl:choose>
            <xsl:when test="contains($rule, 'DROP')">
              <Deny>
                <xsl:copy-of select="$body"/>
              </Deny>
            </xsl:when>
            <xsl:otherwise>
              <Permit>
                <xsl:copy-of select="$body"/>
              </Permit>
            </xsl:otherwise>
          </xsl:choose>
        </Network>
      </EventDetail>
    </Event>
  </xsl:template>

</xsl:stylesheet>
