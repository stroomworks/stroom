<?xml version="1.0" encoding="UTF-8"?>
<!-- The fixed-width translation learned in the sixth run (2 December 2026), as it was on the development
     instance: an action the sample did not hold becomes a Logon. -->
<xsl:stylesheet version="2.0"
                xmlns="event-logging:3"
                xmlns:xsl="http://www.w3.org/1999/XSL/Transform"
                xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                xmlns:stroom="stroom"
                xpath-default-namespace="records:2"
                exclude-result-prefixes="stroom"><xsl:mode xmlns:xsl="http://www.w3.org/1999/XSL/Transform" on-multiple-match="fail"/>

  <xsl:template match="/records">
    <Events xsi:schemaLocation="event-logging:3 file://event-logging-v4.1.0.xsd" Version="4.1.0">
      <xsl:apply-templates select="record"/>
    </Events>
  </xsl:template>

  <xsl:template match="record">
    <xsl:variable name="time" select="string(data[@name='time']/@value)"/>
    <xsl:variable name="user" select="normalize-space(data[@name='user']/@value)"/>
    <xsl:variable name="terminal" select="normalize-space(data[@name='terminal']/@value)"/>
    <xsl:variable name="action" select="upper-case(normalize-space(data[@name='action']/@value))"/>
    <xsl:variable name="result" select="upper-case(normalize-space(data[@name='result']/@value))"/>
    <xsl:variable name="reason" select="normalize-space(data[@name='reason']/@value)"/>
    <Event>
      <EventTime>
        <TimeCreated>
          <xsl:value-of select="stroom:format-date($time, 'yyyyMMddHHmmss')"/>
        </TimeCreated>
      </EventTime>
      <EventSource>
        <System>
          <Name>SMART-FIXED_WIDTH-EVENTS</Name>
          <Environment>Production</Environment>
        </System>
        <Generator>Fixed width security log</Generator>
        <Device>
          <HostName><xsl:value-of select="$terminal"/></HostName>
        </Device>
        <User>
          <Id><xsl:value-of select="$user"/></Id>
        </User>
      </EventSource>
      <EventDetail>
        <TypeId>
          <xsl:value-of select="concat($action, '_', $result)"/>
        </TypeId>
        <Authenticate>
          <Action>
            <xsl:choose>
              <xsl:when test="$action = 'LOGON'">Logon</xsl:when>
              <xsl:when test="$action = 'LOGOFF'">Logoff</xsl:when>
              <xsl:otherwise>Logon</xsl:otherwise>
            </xsl:choose>
          </Action>
          <User>
            <Id><xsl:value-of select="$user"/></Id>
          </User>
          <Outcome>
            <Success>
              <xsl:value-of select="if ($result = 'GRANTED') then 'true' else 'false'"/>
            </Success>
            <Description><xsl:value-of select="$reason"/></Description>
          </Outcome>
        </Authenticate>
      </EventDetail>
    </Event>
  </xsl:template>

</xsl:stylesheet>
