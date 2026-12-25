package com.ecampus.model;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;

/**
 * A section (A, B, C...) of a batch. Sections are created once per batch and stay fixed for the
 * whole program, so there is no academic-year column. Soft delete via {@code secrowstate}.
 */
@Entity
@Table(name = "batchsections", schema = "ec2")
public class BatchSections {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "batchsections_gen")
    @SequenceGenerator(name = "batchsections_gen", sequenceName = "ec2.batchsections_seq", allocationSize = 1)
    @Column(name = "secid")
    private Long secid;

    @Column(name = "secbchid", nullable = false)
    private Long secbchid;

    @Column(name = "secname", nullable = false, length = 10)
    private String secname;

    @Column(name = "seccapacity")
    private Integer seccapacity;

    @Column(name = "secrowstate", nullable = false)
    private Long secrowstate = 1L;

    @Column(name = "seccreatedby")
    private Long seccreatedby;

    @Column(name = "seccreatedat")
    private LocalDateTime seccreatedat;

    @Column(name = "seclastupdatedby")
    private Long seclastupdatedby;

    @Column(name = "seclastupdatedat")
    private LocalDateTime seclastupdatedat;

    public Long getSecid() { return secid; }
    public void setSecid(Long secid) { this.secid = secid; }
    public Long getSecbchid() { return secbchid; }
    public void setSecbchid(Long secbchid) { this.secbchid = secbchid; }
    public String getSecname() { return secname; }
    public void setSecname(String secname) { this.secname = secname; }
    public Integer getSeccapacity() { return seccapacity; }
    public void setSeccapacity(Integer seccapacity) { this.seccapacity = seccapacity; }
    public Long getSecrowstate() { return secrowstate; }
    public void setSecrowstate(Long secrowstate) { this.secrowstate = secrowstate; }
    public Long getSeccreatedby() { return seccreatedby; }
    public void setSeccreatedby(Long seccreatedby) { this.seccreatedby = seccreatedby; }
    public LocalDateTime getSeccreatedat() { return seccreatedat; }
    public void setSeccreatedat(LocalDateTime seccreatedat) { this.seccreatedat = seccreatedat; }
    public Long getSeclastupdatedby() { return seclastupdatedby; }
    public void setSeclastupdatedby(Long seclastupdatedby) { this.seclastupdatedby = seclastupdatedby; }
    public LocalDateTime getSeclastupdatedat() { return seclastupdatedat; }
    public void setSeclastupdatedat(LocalDateTime seclastupdatedat) { this.seclastupdatedat = seclastupdatedat; }
}
