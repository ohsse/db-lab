// kafka/src/main/java/lab/command/failure/ControlCommand.java
package lab.command.failure;

/**
 * 모듈 2의 설비 제어 명령. 모두 절대값(이 값으로 맞춘다)이라 두 번 와도 괜찮지만, 순서가 바뀌면 틀린다.
 *
 * @param eventId   명령을 만든 쪽이 붙인 고유 번호. 재시도·재처리에도 같다
 * @param seq       설비별 순번. 명령을 만든 쪽이 1씩 올린다. 늦게 온 명령을 가려내는 열쇠다
 * @param expiresAt 이 시각(epoch 밀리초)이 지나면 실행하지 않는다. 명령을 만든 쪽이 붙인다
 */
record ControlCommand(String eventId, String deviceId, long seq, int value, long expiresAt) {}
