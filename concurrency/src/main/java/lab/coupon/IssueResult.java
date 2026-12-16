// concurrency/src/main/java/lab/coupon/IssueResult.java
package lab.coupon;

/** 발급 요청의 결과. 정상 거절(품절·중복)과 처리 실패를 섞어 세지 않는다. */
public enum IssueResult { SUCCESS, SOLD_OUT, DUPLICATED, FAILED }
