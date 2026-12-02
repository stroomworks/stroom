<?xml version="1.0" encoding="UTF-8"?>
<xsl:stylesheet version="2.0"
                xmlns:xsl="http://www.w3.org/1999/XSL/Transform"
                xmlns="event-logging:3"
                xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                xmlns:stroom="stroom"
                xpath-default-namespace="records:2"
                exclude-result-prefixes="stroom">

  <xsl:template match="/">
    <Events xsi:schemaLocation="event-logging:3 file://event-logging-v3.0.0.xsd" Version="3.0.0">
      <xsl:apply-templates select="//record"/>
    </Events>
  </xsl:template>

  <xsl:template match="record">
    <xsl:variable name="who" select="normalize-space(data[@name='who']/@value)"/>
    <xsl:variable name="event" select="upper-case(normalize-space(data[@name='event']/@value))"/>
    <xsl:variable name="status" select="upper-case(normalize-space(data[@name='status']/@value))"/>
    <xsl:choose>
      <xsl:when test="not($event = ('CONNECT', 'DISCONNECT'))">
        <Skipped xmlns="learningflow:skips" reason="an event the sample did not hold ({$event})"/>
      </xsl:when>
      <xsl:when test="not($status = ('OK', 'FAIL'))">
        <Skipped xmlns="learningflow:skips" reason="a status the sample did not hold ({$status})"/>
      </xsl:when>
      <xsl:otherwise>
        <Event>
          <EventTime>
            <TimeCreated><xsl:value-of select="stroom:format-date(data[@name='when']/@value, 'yyyy-MM-dd HH:mm:ss')"/></TimeCreated>
          </EventTime>
          <EventSource>
            <System>
              <Name>Remote access</Name>
              <Environment>Production</Environment>
            </System>
            <Generator>VPN gateway log</Generator>
            <Device>
              <Name><xsl:value-of select="data[@name='gateway']/@value"/></Name>
            </Device>
            <User>
              <Id><xsl:value-of select="$who"/></Id>
            </User>
          </EventSource>
          <EventDetail>
            <TypeId><xsl:value-of select="$event"/></TypeId>
            <Authenticate>
              <Action><xsl:value-of select="if ($event = 'CONNECT') then 'Logon' else 'Logoff'"/></Action>
              <User>
                <Id><xsl:value-of select="$who"/></Id>
              </User>
              <Outcome>
                <Success><xsl:value-of select="$status = 'OK'"/></Success>
              </Outcome>
            </Authenticate>
          </EventDetail>
        </Event>
      </xsl:otherwise>
    </xsl:choose>
  </xsl:template>
</xsl:stylesheet>
